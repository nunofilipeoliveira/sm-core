-- =====================================================================
-- SM-CORE | WhatsApp por WAHA: notificações automáticas (tipos, fila,
-- registo de envios, silêncio e reenvio)
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS de MariaDB; não é MySQL).
-- Melhoria: whatsapp-waha-notificacoes (desenho
-- .melhorias/whatsapp-waha-notificacoes/02-desenho.md v1.1, secção 3,
-- tarefa dba-1; especificação 01 v1.2).
-- Depende da V29 (waha_sessao). Não toca nas tabelas whatsapp_* (V24-V26),
-- nem em utilizadores, staff ou jogador. V1-V29 não mudam.
--
-- Objetivo:
--   - Guardar, por clube, o canal de cada tipo de mensagem automática
--     (WAHA / META / NENHUM), o modelo do texto, a sessão WAHA de origem e,
--     nos tipos para treinadores/ADMIN, os grupos de destinatários.
--   - Guardar, por clube, o silêncio noturno e o reenvio manual.
--   - Persistir a fila de envio e o registo de cada mensagem automática
--     (um evento -> uma linha por pessoa e contacto), com o estado de
--     receção (ACK) recebido pelo webhook.
--   Sem linha em waha_config/waha_tipo = valores por omissão do backend
--   (publicação = META, restantes = NENHUM; silêncio desligado 22:00-08:00;
--   reenvio ligado). Sem DML: nada se semeia.
--
-- O que cria (4 tabelas novas; InnoDB, utf8mb4_uca1400_ai_ci, como V29):
--   waha_config (raiz, PK tenant_id; sem FK de tenant: não há tabela de tenants)
--     - fk_waha_config_utilizador -> utilizadores(id)
--     - chk_waha_config_silencio, chk_waha_config_reenvio,
--       chk_waha_config_intervalo (silencio_inicio <> silencio_fim)
--   waha_tipo (raiz, com tenant_id)
--     - uq_waha_tipo (tenant_id, tipo)
--     - staff_treinadores: '1' = enviar aos treinadores da equipa
--     - staff_admins: '1' = enviar a TODOS os ADMIN ativos do clube
--       (decisão final do dono; não só os ligados à equipa). Só usadas nos
--       tipos para treinadores/ADMIN; ignoradas nos outros.
--     - fk_waha_tipo_sessao     -> waha_sessao(id)
--     - fk_waha_tipo_utilizador -> utilizadores(id)
--     - chk_waha_tipo_canal, chk_waha_tipo_staff_treinadores,
--       chk_waha_tipo_staff_admins
--   waha_evento (raiz, com tenant_id): um por evento que gerou mensagens
--     - fk_waha_evento_utilizador -> utilizadores(id) (NULL na convocatória)
--   waha_envio (filha de waha_evento, sem tenant_id: herda pelo join)
--     - fk_waha_envio_evento     -> waha_evento(id)
--     - fk_waha_envio_sessao     -> waha_sessao(id)
--     - fk_waha_envio_utilizador -> utilizadores(id) (quem reenviou)
--     - chk_waha_envio_estado
--     - tipo_pessoa JOGADOR / STAFF / UTILIZADOR, sem CHECK (como no desenho)
--   Total: 4 tabelas, 7 FKs (todas RESTRICT), 7 CHECKs, 1 índice único
--   (além das PK).
--   Caso especial: se waha_tipo já existir de uma versão anterior do
--   desenho (sem staff_treinadores/staff_admins), o passo 2b acrescenta as
--   duas colunas (ADD COLUMN IF NOT EXISTS). Nesse caso os 2 CHECKs dessas
--   colunas ficam ao nível da coluna, com o nome da coluna em vez de
--   chk_waha_tipo_staff_* (a contagem continua 7).
--
-- Verificações (feitas no dump .claude/docs/schema-testes.sql, MariaDB
-- 11.8.6, de 2026-11-12, anterior à V29; NÃO na BD viva):
--   - utilizadores.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB,
--     utf8mb3 (o charset não conta numa FK de inteiros, como V29).
--   - waha_sessao.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB (pela V29,
--     não pelo dump; a pré-condição 0 confirma-o ao aplicar).
--   - Nenhuma tabela waha_config/waha_tipo/waha_evento/waha_envio em
--     V1-V29 nem no dump.
--
-- QUERIES DE VERIFICAÇÃO (só leitura; correr à mão ANTES de aplicar):
-- SELECT TABLE_NAME, ENGINE FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('utilizadores','waha_sessao');
--    -- 2 linhas, InnoDB
-- SELECT TABLE_NAME, COLUMN_TYPE, COLUMN_KEY FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('utilizadores','waha_sessao')
--    AND COLUMN_NAME = 'id';
--    -- 2 linhas, int(11) PRI
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio');
--    -- esperado: 0 linhas (se houver, o IF NOT EXISTS ignorava-as em silêncio)
-- SELECT CONSTRAINT_NAME, TABLE_NAME FROM information_schema.TABLE_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE()
--    AND (CONSTRAINT_NAME LIKE '%waha_config%' OR CONSTRAINT_NAME LIKE '%waha_tipo%'
--      OR CONSTRAINT_NAME LIKE '%waha_evento%' OR CONSTRAINT_NAME LIKE '%waha_envio%');
--    -- esperado: 0 linhas (nomes de constraints são únicos no schema)
-- SELECT @@version;   -- 11.8.x
--
-- Impacto nos dados existentes:
--   Nenhum. Sem INSERT/UPDATE/DELETE. Não altera tabelas existentes:
--   utilizadores e waha_sessao só passam a ser referidas por FKs novas.
--   As tabelas novas ficam vazias; o backend atual não as lê.
--   Efeito das FKs novas (só quando houver linhas): um utilizadores.id que
--   alterou uma configuração/tipo, originou um evento ou reenviou uma
--   mensagem deixa de poder ser apagado (RESTRICT, como V29); uma
--   waha_sessao usada num tipo ou num envio também não (as sessões só se
--   marcam removidas, estado '0'); um waha_evento com envios também não.
--   Locks: criar FKs para utilizadores e waha_sessao toma um lock de
--   metadados curto nessas tabelas (espera por transações abertas nelas).
--   Tabelas novas e vazias: sem cópia de dados.
--
-- Dados pessoais: waha_envio guarda o número mascarado (9******78) e,
--   só temporariamente, o número completo (numero_envio) e o texto final
--   (texto), enquanto a mensagem pode sair (até 7 dias nas não enviadas
--   reenviáveis); o backend limpa-os depois. O texto das mensagens a
--   treinadores/ADMIN leva o nome do atleta e o período, NUNCA o motivo nem a
--   categoria da ausência/indisponibilidade. waha_evento.descricao não
--   leva nomes de pessoas. Registo sem limpeza automática (12 meses,
--   limpeza manual).
--
-- Idempotência:
--   CREATE TABLE IF NOT EXISTS, com FKs, índices e CHECKs dentro do CREATE
--   (como V29), pela ordem waha_config, waha_tipo, waha_evento, waha_envio
--   (waha_envio referencia waha_evento); depois ALTER TABLE waha_tipo ADD
--   COLUMN IF NOT EXISTS (não faz nada se as colunas já existirem). Correr
--   duas vezes não dá erro. Atenção: se uma tabela já existir com outra
--   definição, o IF NOT EXISTS ignora-a em silêncio (ver o SELECT de estado
--   e o diagnóstico).
--   NÃO TESTADO: o agente não executa scripts. Correr duas vezes no schema
--   de testes fica para o dono.
--
-- Ordem de aplicação:
--   DEPOIS da V29 e ANTES do backend das notificações WAHA (sem a V30 as
--   rotas novas dão 500, o canal cai no omissão de erro e o agendador
--   escreve um erro por minuto no log). Primeiro no schema de testes,
--   depois em produção. Pode ir sozinha: é inerte para o backend atual.
--
-- Reversão (manual, só pelo dono, e só DEPOIS de repor um backend
-- anterior; perde a configuração e o registo de envios; mensagens ainda
-- na fila não saem):
--   DROP TABLE waha_envio;
--   DROP TABLE waha_evento;
--   DROP TABLE waha_tipo;
--   DROP TABLE waha_config;
--   (por esta ordem: waha_envio referencia waha_evento)
-- =====================================================================

SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: utilizadores e waha_sessao InnoDB com id int(11) PK
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V30_requer_utilizadores_e_waha_sessao' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes de qualquer CREATE.
-- shortcut: tabela inexistente em vez de SIGNAL, porque SIGNAL fora de um
-- bloco BEGIN...END exige mudar o DELIMITER no cliente (como a V29).
SET @sql = IF(
  (SELECT COUNT(*)
     FROM information_schema.TABLES t
     JOIN information_schema.COLUMNS c
       ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
    WHERE t.TABLE_SCHEMA = DATABASE()
      AND t.TABLE_NAME IN ('utilizadores','waha_sessao')
      AND t.ENGINE = 'InnoDB'
      AND c.COLUMN_NAME = 'id'
      AND c.COLUMN_TYPE = 'int(11)'
      AND c.COLUMN_KEY = 'PRI') = 2,
  'DO 0',
  'SELECT 1 FROM ERRO_V30_requer_utilizadores_e_waha_sessao');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) waha_config
-- =====================================================================
CREATE TABLE IF NOT EXISTS waha_config (
  tenant_id               INT(11)    NOT NULL COMMENT 'Clube (sem FK: não há tabela de tenants)',
  silencio                VARCHAR(1) NOT NULL DEFAULT '0' COMMENT '1 silêncio ligado / 0 desligado',
  silencio_inicio         TIME       NOT NULL DEFAULT '22:00:00' COMMENT 'Hora de Lisboa; pode atravessar a meia-noite',
  silencio_fim            TIME       NOT NULL DEFAULT '08:00:00' COMMENT 'Hora de Lisboa',
  reenvio_manual          VARCHAR(1) NOT NULL DEFAULT '1' COMMENT '1 permite reenvio manual / 0 não',
  data_alteracao          DATETIME   NOT NULL,
  id_utilizador_alteracao INT(11)    NOT NULL COMMENT 'utilizadores.id',
  PRIMARY KEY (tenant_id),
  KEY idx_waha_config_utilizador (id_utilizador_alteracao),
  CONSTRAINT fk_waha_config_utilizador FOREIGN KEY (id_utilizador_alteracao) REFERENCES utilizadores (id),
  CONSTRAINT chk_waha_config_silencio CHECK (silencio IN ('0','1')),
  CONSTRAINT chk_waha_config_reenvio CHECK (reenvio_manual IN ('0','1')),
  CONSTRAINT chk_waha_config_intervalo CHECK (silencio_inicio <> silencio_fim)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 2) waha_tipo
-- =====================================================================
-- Sem CHECK em tipo: o catálogo (12 tipos) está no código (WahaFormato).
CREATE TABLE IF NOT EXISTS waha_tipo (
  id                      INT(11)       NOT NULL AUTO_INCREMENT,
  tenant_id               INT(11)       NOT NULL COMMENT 'Clube (sem FK: não há tabela de tenants)',
  tipo                    VARCHAR(30)   NOT NULL COMMENT 'Código do catálogo (ex.: MICRO_CICLO_PUBLICADO, AUSENCIA_INDICADA)',
  canal                   VARCHAR(6)    NOT NULL COMMENT 'WAHA / META / NENHUM',
  modelo                  VARCHAR(1000) NULL DEFAULT NULL COMMENT 'Texto com variáveis {nome}, {atleta}, ...',
  id_sessao               INT(11)       NULL DEFAULT NULL COMMENT 'waha_sessao.id (sessão de origem)',
  staff_treinadores       VARCHAR(1)    NOT NULL DEFAULT '1' COMMENT 'Tipos de staff: 1 envia aos treinadores da equipa',
  staff_admins            VARCHAR(1)    NOT NULL DEFAULT '1' COMMENT 'Tipos de staff: 1 envia a todos os ADMIN ativos do clube',
  data_alteracao          DATETIME      NOT NULL,
  id_utilizador_alteracao INT(11)       NOT NULL COMMENT 'utilizadores.id',
  PRIMARY KEY (id),
  UNIQUE KEY uq_waha_tipo (tenant_id, tipo),
  KEY idx_waha_tipo_sessao (id_sessao),
  KEY idx_waha_tipo_utilizador (id_utilizador_alteracao),
  CONSTRAINT fk_waha_tipo_sessao FOREIGN KEY (id_sessao) REFERENCES waha_sessao (id),
  CONSTRAINT fk_waha_tipo_utilizador FOREIGN KEY (id_utilizador_alteracao) REFERENCES utilizadores (id),
  CONSTRAINT chk_waha_tipo_canal CHECK (canal IN ('WAHA','META','NENHUM')),
  CONSTRAINT chk_waha_tipo_staff_treinadores CHECK (staff_treinadores IN ('0','1')),
  CONSTRAINT chk_waha_tipo_staff_admins CHECK (staff_admins IN ('0','1'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- 2b) waha_tipo criada antes com a versão anterior do desenho: acrescenta
-- as duas colunas (sem efeito se já existirem, que é o caso normal).
ALTER TABLE waha_tipo
  ADD COLUMN IF NOT EXISTS staff_treinadores VARCHAR(1) NOT NULL DEFAULT '1'
    COMMENT 'Tipos de staff: 1 envia aos treinadores da equipa'
    CHECK (staff_treinadores IN ('0','1')) AFTER id_sessao,
  ADD COLUMN IF NOT EXISTS staff_admins VARCHAR(1) NOT NULL DEFAULT '1'
    COMMENT 'Tipos de staff: 1 envia a todos os ADMIN ativos do clube'
    CHECK (staff_admins IN ('0','1')) AFTER staff_treinadores;

-- =====================================================================
-- 3) waha_evento
-- =====================================================================
CREATE TABLE IF NOT EXISTS waha_evento (
  id            INT(11)      NOT NULL AUTO_INCREMENT,
  tenant_id     INT(11)      NOT NULL COMMENT 'Clube (sem FK: não há tabela de tenants)',
  tipo          VARCHAR(30)  NOT NULL COMMENT 'Código do catálogo',
  id_referencia INT(11)      NULL DEFAULT NULL COMMENT 'micro_ciclo.id / jogo.id / treino.id / indisponibilidade.id (sem FK)',
  descricao     VARCHAR(100) NOT NULL COMMENT 'Ex.: Micro ciclo 28/12; sem nomes de pessoas',
  datacriacao   DATETIME     NOT NULL,
  id_utilizador INT(11)      NULL DEFAULT NULL COMMENT 'utilizadores.id (autor); NULL na convocatória',
  PRIMARY KEY (id),
  KEY idx_waha_evento_tenant (tenant_id, id),
  KEY idx_waha_evento_utilizador (id_utilizador),
  CONSTRAINT fk_waha_evento_utilizador FOREIGN KEY (id_utilizador) REFERENCES utilizadores (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 4) waha_envio
-- =====================================================================
-- idx_waha_envio_mensagem (id_sessao, id_mensagem): procura do webhook;
-- serve também de índice à FK de id_sessao (como waha_teste na V29).
CREATE TABLE IF NOT EXISTS waha_envio (
  id                    INT(11)      NOT NULL AUTO_INCREMENT COMMENT 'Também a ordem da fila',
  id_evento             INT(11)      NOT NULL COMMENT 'waha_evento.id (o tenant vem daqui)',
  id_sessao             INT(11)      NULL DEFAULT NULL COMMENT 'waha_sessao.id',
  tipo_pessoa           VARCHAR(10)  NOT NULL COMMENT 'JOGADOR / STAFF / UTILIZADOR',
  id_pessoa             INT(11)      NOT NULL COMMENT 'jogador.id / staff.id / utilizadores.id (sem FK)',
  tipo_entrada          VARCHAR(10)  NULL DEFAULT NULL COMMENT 'Entrada da lista de destinatários (só tipos de atleta)',
  id_entrada            INT(11)      NULL DEFAULT NULL COMMENT 'whatsapp_destinatario.id (sem FK)',
  contacto              VARCHAR(10)  NOT NULL COMMENT 'ATLETA / PAI / MAE / STAFF / TREINADOR / ADMIN',
  numero_mascarado      VARCHAR(20)  NULL DEFAULT NULL COMMENT '9******78 (nunca o número completo)',
  numero_envio          VARCHAR(12)  NULL DEFAULT NULL COMMENT 'Temporário: 351 + 9 dígitos, limpo ao sair da fila',
  texto                 TEXT         NULL DEFAULT NULL COMMENT 'Temporário: texto final, limpo ao sair da fila',
  tamanho_texto         SMALLINT     NULL DEFAULT NULL COMMENT 'Tamanho do texto em code points',
  estado                VARCHAR(25)  NOT NULL,
  id_mensagem           VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL DEFAULT NULL COMMENT 'Segmento final do id WAHA (sem o número)',
  erro                  VARCHAR(255) NULL DEFAULT NULL COMMENT 'Saneado (sem números)',
  reenvios              TINYINT      NOT NULL DEFAULT 0,
  data_reenvio          DATETIME     NULL DEFAULT NULL,
  id_utilizador_reenvio INT(11)      NULL DEFAULT NULL COMMENT 'utilizadores.id (último reenvio manual)',
  datacriacao           DATETIME     NOT NULL,
  data_envio            DATETIME     NULL DEFAULT NULL COMMENT 'Pedido à WAHA',
  data_enviado          DATETIME     NULL DEFAULT NULL COMMENT 'ACK 1',
  data_entregue         DATETIME     NULL DEFAULT NULL COMMENT 'ACK 2',
  data_lido             DATETIME     NULL DEFAULT NULL COMMENT 'ACK 3/4',
  PRIMARY KEY (id),
  KEY idx_waha_envio_mensagem (id_sessao, id_mensagem),
  KEY idx_waha_envio_fila (estado, id_sessao, id),
  KEY idx_waha_envio_evento (id_evento),
  KEY idx_waha_envio_utilizador (id_utilizador_reenvio),
  CONSTRAINT fk_waha_envio_evento FOREIGN KEY (id_evento) REFERENCES waha_evento (id),
  CONSTRAINT fk_waha_envio_sessao FOREIGN KEY (id_sessao) REFERENCES waha_sessao (id),
  CONSTRAINT fk_waha_envio_utilizador FOREIGN KEY (id_utilizador_reenvio) REFERENCES utilizadores (id),
  CONSTRAINT chk_waha_envio_estado CHECK (estado IN (
    'EM_FILA','EM_ESPERA','EM_ENVIO','A_ENVIAR','ENVIADO','ENTREGUE','LIDO',
    'FALHOU','SEM_WHATSAPP','SEM_NUMERO','NUMERO_INVALIDO','DUPLICADO',
    'INATIVO','SEM_SESSAO','SESSAO_NAO_LIGADA','NAO_ENVIADA_REINICIO'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 5) Estado (só leitura): esperado tabelas = 4, fks = 7, checks = 7,
--    unicos = 1, linhas_* = 0 (na 1.ª aplicação).
-- =====================================================================
SELECT
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio')) AS tabelas,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio')) AS fks,
  (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio')) AS checks,
  (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio')
      AND CONSTRAINT_TYPE = 'UNIQUE') AS unicos,
  (SELECT COUNT(*) FROM waha_config) AS linhas_config,
  (SELECT COUNT(*) FROM waha_tipo) AS linhas_tipo,
  (SELECT COUNT(*) FROM waha_evento) AS linhas_evento,
  (SELECT COUNT(*) FROM waha_envio) AS linhas_envio;

-- =====================================================================
-- 6) Diagnóstico (opcional, só leitura) - correr à mão depois de aplicar
-- =====================================================================
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio');
--    -- 4 linhas, InnoDB, utf8mb4_uca1400_ai_ci
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, COLLATION_NAME, IS_NULLABLE, COLUMN_DEFAULT
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio')
--  ORDER BY TABLE_NAME, ORDINAL_POSITION;
--    -- waha_config 7 colunas, waha_tipo 10, waha_evento 7, waha_envio 23;
--    -- waha_envio.id_mensagem em utf8mb4_bin
-- SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE
--   FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio')
--  ORDER BY TABLE_NAME, CONSTRAINT_NAME;
--    -- 7 FKs, todas RESTRICT
-- SELECT TABLE_NAME, CONSTRAINT_NAME, LEVEL, CHECK_CLAUSE
--   FROM information_schema.CHECK_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio');
--    -- 7 linhas
-- SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('waha_config','waha_tipo','waha_evento','waha_envio')
--  ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX;
--    -- uq_waha_tipo NON_UNIQUE = 0 (tenant_id, tipo)
-- SELECT COUNT(*) FROM utilizadores;   -- igual antes e depois de aplicar
-- SELECT COUNT(*) FROM waha_sessao;    -- igual antes e depois de aplicar
-- Se um FOREIGN KEY falhar com errno 150: SHOW ENGINE INNODB STATUS
-- (LATEST FOREIGN KEY ERROR).
--
-- Teste das restrições (só no schema de testes; tudo desfeito no ROLLBACK;
-- trocar 1 por um utilizadores.id existente):
-- START TRANSACTION;
-- INSERT INTO waha_tipo (tenant_id, tipo, canal, data_alteracao, id_utilizador_alteracao)
--   VALUES (3, 'AUSENCIA_INDICADA', 'NENHUM', NOW(), 1);
-- INSERT INTO waha_tipo (tenant_id, tipo, canal, data_alteracao, id_utilizador_alteracao)
--   VALUES (3, 'AUSENCIA_INDICADA', 'NENHUM', NOW(), 1);
--    -- esperado: erro 1062 Duplicate entry ... uq_waha_tipo
-- INSERT INTO waha_tipo (tenant_id, tipo, canal, data_alteracao, id_utilizador_alteracao)
--   VALUES (3, 'AUSENCIA_ANULADA', 'SMS', NOW(), 1);
--    -- esperado: erro 4025 CONSTRAINT chk_waha_tipo_canal failed
-- INSERT INTO waha_config (tenant_id, silencio_inicio, silencio_fim, data_alteracao, id_utilizador_alteracao)
--   VALUES (3, '22:00:00', '22:00:00', NOW(), 1);
--    -- esperado: erro 4025 CONSTRAINT chk_waha_config_intervalo failed
-- ROLLBACK;
