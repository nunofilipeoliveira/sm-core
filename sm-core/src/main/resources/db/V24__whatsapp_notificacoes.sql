-- =====================================================================
-- SM-CORE | Notificações por WhatsApp na publicação do micro ciclo
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS de MariaDB; não é MySQL).
-- Melhoria: notificacoes-whatsapp (desenho
-- .melhorias/notificacoes-whatsapp/02-desenho.md, secção 3, tarefa DBA-1).
-- Depende da V7 (micro_ciclo; o passo 0 pára o script se faltar).
-- V1-V23 não mudam.
--
-- Objetivo:
--   - Guardar, por clube, se o envio por WhatsApp está ligado, quem o
--     mudou e quando (com histórico de cada mudança).
--   - Guardar os destinatários configurados (jogador, staff ou equipa).
--   - Guardar o registo de cada tentativa de envio (publicação ou teste),
--     só com o número mascarado.
--   O token e o Phone Number ID da Meta NUNCA vão para a BD (ficam na
--   configuração do servidor).
--
-- O que cria (4 tabelas novas, nenhuma alterada; InnoDB,
-- utf8mb4_uca1400_ai_ci, como V7/V17):
--   whatsapp_config (raiz, PK tenant_id; uma linha por clube; sem linha =
--     desligado; sem FK de tenant: não há tabela de tenants)
--     - fk_whatsapp_config_utilizador -> utilizadores(id)
--     - chk_whatsapp_config_estado
--   whatsapp_config_historico (raiz, com tenant_id)
--     - idx_whatsapp_config_historico_tenant (tenant_id, data)
--     - fk_whatsapp_config_historico_utilizador -> utilizadores(id)
--     - chk_whatsapp_config_historico_estado
--   whatsapp_destinatario (raiz, com tenant_id; referência polimórfica
--     tipo + id_referencia SEM FK: EquipaHelper.deleteEscalaoEpoca apaga
--     equipas e uma FK partia esse fluxo; o backend valida o tenant)
--     - uq_whatsapp_destinatario (tenant_id, tipo, id_referencia)
--     - fk_whatsapp_destinatario_utilizador -> utilizadores(id)
--     - chk_whatsapp_destinatario_tipo, chk_whatsapp_destinatario_referencia
--   whatsapp_envio (raiz, com tenant_id; registo das tentativas)
--     - idx_whatsapp_envio_tenant_data (tenant_id, data_envio)
--     - fk_whatsapp_envio_micro_ciclo -> micro_ciclo(id) ON DELETE SET NULL
--     - fk_whatsapp_envio_utilizador  -> utilizadores(id)
--     - chk_whatsapp_envio_origem, chk_whatsapp_envio_tipo_pessoa,
--       chk_whatsapp_envio_tipo_entrada, chk_whatsapp_envio_estado
--   Total: 4 tabelas, 5 FKs, 8 CHECKs.
--
-- Verificações (feitas no dump .claude/docs/schema-testes.sql e na V7;
-- NÃO na BD viva):
--   - utilizadores.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB,
--     utf8mb3 (o charset não conta numa FK de inteiros, como na V7/V17).
--   - micro_ciclo.id: INT(11) NOT NULL AUTO_INCREMENT, PK, InnoDB (V7;
--     micro_ciclo não está no dump; nenhum script posterior altera o id).
--   - Nenhuma tabela whatsapp* no dump nem em V1-V23.
--
-- QUERIES DE VERIFICAÇÃO (só leitura; correr à mão ANTES de aplicar):
-- SELECT TABLE_NAME, ENGINE FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('micro_ciclo','utilizadores');
--    -- 2 linhas, InnoDB
-- SELECT TABLE_NAME, COLUMN_TYPE, COLUMN_KEY FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME = 'id'
--    AND TABLE_NAME IN ('micro_ciclo','utilizadores');
--    -- 2 linhas: int(11) PRI
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%';
--    -- esperado: 0 linhas (se houver, o IF NOT EXISTS ignorava-as em silêncio)
-- SELECT CONSTRAINT_NAME, TABLE_NAME FROM information_schema.TABLE_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME LIKE '%whatsapp%';
--    -- esperado: 0 linhas (nomes de constraints são únicos no schema)
-- SELECT @@version;   -- 11.8.x
--
-- Impacto nos dados existentes:
--   Nenhum. Sem INSERT/UPDATE/DELETE. Não altera micro_ciclo nem
--   utilizadores: só passam a ser referidas por FKs novas. As tabelas
--   novas ficam vazias; o backend atual não as lê. Os 5 clubes ficam
--   desligados (sem linha em whatsapp_config).
--   Efeitos das FKs novas (só quando houver linhas):
--   - um utilizadores.id referido deixa de poder ser apagado (RESTRICT);
--   - apagar um micro_ciclo (eliminaMicroCiclo, só RASCUNHO) põe
--     whatsapp_envio.id_micro_ciclo a NULL; o registo fica.
--   Locks: criar FKs para micro_ciclo e utilizadores toma um lock de
--   metadados curto nessas tabelas (espera por transações abertas nelas).
--   Tabelas novas e vazias: sem cópia de dados.
--
-- Dados pessoais: whatsapp_envio guarda só o número mascarado
--   (9******78), mas o wamid da Meta pode conter o número completo do
--   destinatário (formato não verificado). Guarda-se (decisão do
--   coordenador), mas não é mostrado no ecrã. Entra na limpeza de 12 meses.
--
-- Idempotência:
--   CREATE TABLE IF NOT EXISTS, com FKs, índices e CHECKs dentro do CREATE
--   (como V17/V22). Correr duas vezes não dá erro. Atenção: se uma tabela
--   já existir com outra definição, o IF NOT EXISTS ignora-a em silêncio
--   (ver o SELECT de estado e o diagnóstico no fim).
--   NÃO TESTADO: o agente não executa scripts. A DBA-2 (correr duas vezes
--   no schema de testes) fica para o dono.
--
-- Ordem de aplicação:
--   DEPOIS da V23 e ANTES do backend do WhatsApp (sem a V24 a página
--   WhatsApp dá erro 500 e o envio da publicação falha na thread do
--   WhatsApp; a publicação continua a funcionar). Primeiro no schema de
--   testes, depois em produção. Pode ir sozinha: é inerte para o backend
--   atual.
--
-- Limpeza manual de 12 meses (Q18; NÃO é executada por este script; só o
-- dono, à mão, quando quiser):
--   DELETE FROM whatsapp_envio WHERE data_envio < NOW() - INTERVAL 12 MONTH;
--   (antes, para ver quantas linhas sai:
--    SELECT COUNT(*) FROM whatsapp_envio WHERE data_envio < NOW() - INTERVAL 12 MONTH;)
--
-- Reversão (manual, só pelo dono, e só DEPOIS de repor um backend
-- anterior; perde a configuração, os destinatários e o registo):
--   DROP TABLE whatsapp_envio;
--   DROP TABLE whatsapp_destinatario;
--   DROP TABLE whatsapp_config_historico;
--   DROP TABLE whatsapp_config;
--   (sem FKs entre elas: a ordem é indiferente)
-- =====================================================================

SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: V7 aplicada NESTE schema (micro_ciclo InnoDB) e
--    utilizadores InnoDB, ambas com id int(11) PK
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V24_requer_V7' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes de qualquer CREATE.
-- shortcut: tabela inexistente em vez de SIGNAL, porque SIGNAL fora de um
-- bloco BEGIN...END exige mudar o DELIMITER no cliente (como a V17/V22).
SET @sql = IF(
  (SELECT COUNT(*)
     FROM information_schema.TABLES t
     JOIN information_schema.COLUMNS c
       ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
    WHERE t.TABLE_SCHEMA = DATABASE()
      AND t.TABLE_NAME IN ('micro_ciclo','utilizadores')
      AND t.ENGINE = 'InnoDB'
      AND c.COLUMN_NAME = 'id'
      AND c.COLUMN_TYPE = 'int(11)'
      AND c.COLUMN_KEY = 'PRI') = 2,
  'DO 0',
  'SELECT 1 FROM ERRO_V24_requer_V7');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) whatsapp_config
-- =====================================================================
CREATE TABLE IF NOT EXISTS whatsapp_config (
  tenant_id               INT(11)    NOT NULL COMMENT 'Clube (sem FK: não há tabela de tenants); sem linha = desligado',
  estado                  VARCHAR(1) NOT NULL DEFAULT '0' COMMENT '1 ligado / 0 desligado',
  data_alteracao          DATETIME   NOT NULL COMMENT 'Última mudança',
  id_utilizador_alteracao INT(11)    NOT NULL COMMENT 'utilizadores.id (super-utilizador que mudou)',
  PRIMARY KEY (tenant_id),
  KEY idx_whatsapp_config_utilizador (id_utilizador_alteracao),
  CONSTRAINT fk_whatsapp_config_utilizador FOREIGN KEY (id_utilizador_alteracao) REFERENCES utilizadores (id),
  CONSTRAINT chk_whatsapp_config_estado CHECK (estado IN ('0','1'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 2) whatsapp_config_historico
-- =====================================================================
CREATE TABLE IF NOT EXISTS whatsapp_config_historico (
  id            INT(11)    NOT NULL AUTO_INCREMENT,
  tenant_id     INT(11)    NOT NULL COMMENT 'Clube (sem FK)',
  estado        VARCHAR(1) NOT NULL COMMENT 'Novo valor: 1 ligado / 0 desligado',
  data          DATETIME   NOT NULL,
  id_utilizador INT(11)    NOT NULL COMMENT 'utilizadores.id',
  PRIMARY KEY (id),
  KEY idx_whatsapp_config_historico_tenant (tenant_id, data),
  CONSTRAINT fk_whatsapp_config_historico_utilizador FOREIGN KEY (id_utilizador) REFERENCES utilizadores (id),
  CONSTRAINT chk_whatsapp_config_historico_estado CHECK (estado IN ('0','1'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 3) whatsapp_destinatario
-- =====================================================================
CREATE TABLE IF NOT EXISTS whatsapp_destinatario (
  id                    INT(11)     NOT NULL AUTO_INCREMENT,
  tenant_id             INT(11)     NOT NULL COMMENT 'Clube (sem FK)',
  tipo                  VARCHAR(20) NOT NULL COMMENT 'JOGADOR / STAFF / EQUIPA',
  id_referencia         INT(11)     NOT NULL COMMENT 'jogador.id, staff.id ou escalao_epoca.id, conforme tipo (sem FK)',
  datacriacao           DATETIME    NOT NULL,
  id_utilizador_criacao INT(11)     NOT NULL COMMENT 'utilizadores.id',
  PRIMARY KEY (id),
  UNIQUE KEY uq_whatsapp_destinatario (tenant_id, tipo, id_referencia),
  KEY idx_whatsapp_destinatario_utilizador (id_utilizador_criacao),
  CONSTRAINT fk_whatsapp_destinatario_utilizador FOREIGN KEY (id_utilizador_criacao) REFERENCES utilizadores (id),
  CONSTRAINT chk_whatsapp_destinatario_tipo CHECK (tipo IN ('JOGADOR','STAFF','EQUIPA')),
  CONSTRAINT chk_whatsapp_destinatario_referencia CHECK (id_referencia > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 4) whatsapp_envio
-- =====================================================================
-- Sem CHECK a cruzar origem com id_micro_ciclo: o ON DELETE SET NULL
-- violá-lo-ia ao apagar um micro ciclo.
CREATE TABLE IF NOT EXISTS whatsapp_envio (
  id               INT(11)      NOT NULL AUTO_INCREMENT,
  tenant_id        INT(11)      NOT NULL COMMENT 'Clube (sem FK)',
  origem           VARCHAR(20)  NOT NULL COMMENT 'PUBLICACAO / TESTE',
  id_micro_ciclo   INT(11)      NULL DEFAULT NULL COMMENT 'micro_ciclo.id; só em PUBLICACAO; NULL se o micro ciclo for apagado',
  tipo_pessoa      VARCHAR(20)  NULL DEFAULT NULL COMMENT 'JOGADOR / STAFF; NULL no teste',
  id_pessoa        INT(11)      NULL DEFAULT NULL COMMENT 'jogador.id ou staff.id (sem FK)',
  tipo_entrada     VARCHAR(20)  NULL DEFAULT NULL COMMENT 'Entrada que originou: JOGADOR / STAFF / EQUIPA; NULL no teste',
  id_entrada       INT(11)      NULL DEFAULT NULL COMMENT 'Cópia de whatsapp_destinatario.id_referencia (a entrada pode ser removida)',
  numero_mascarado VARCHAR(20)  NULL DEFAULT NULL COMMENT '9******78; NULL sem número ou inválido (nunca o número completo)',
  estado           VARCHAR(20)  NOT NULL COMMENT 'ENVIADO / FALHOU / SEM_NUMERO / NUMERO_INVALIDO / DUPLICADO / INATIVO / NAO_CONFIGURADO',
  wamid            VARCHAR(128) NULL DEFAULT NULL COMMENT 'Id da Meta, só em ENVIADO; pode conter o número: não mostrar no ecrã',
  erro             VARCHAR(255) NULL DEFAULT NULL COMMENT 'código: mensagem, saneado (sem ids nem números)',
  id_utilizador    INT(11)      NOT NULL COMMENT 'utilizadores.id (quem publicou ou pediu o teste)',
  data_envio       DATETIME     NOT NULL COMMENT 'Momento da tentativa',
  PRIMARY KEY (id),
  KEY idx_whatsapp_envio_tenant_data (tenant_id, data_envio),
  KEY idx_whatsapp_envio_micro_ciclo (id_micro_ciclo),
  KEY idx_whatsapp_envio_utilizador (id_utilizador),
  CONSTRAINT fk_whatsapp_envio_micro_ciclo FOREIGN KEY (id_micro_ciclo) REFERENCES micro_ciclo (id) ON DELETE SET NULL,
  CONSTRAINT fk_whatsapp_envio_utilizador FOREIGN KEY (id_utilizador) REFERENCES utilizadores (id),
  CONSTRAINT chk_whatsapp_envio_origem CHECK (origem IN ('PUBLICACAO','TESTE')),
  CONSTRAINT chk_whatsapp_envio_tipo_pessoa CHECK (tipo_pessoa IS NULL OR tipo_pessoa IN ('JOGADOR','STAFF')),
  CONSTRAINT chk_whatsapp_envio_tipo_entrada CHECK (tipo_entrada IS NULL OR tipo_entrada IN ('JOGADOR','STAFF','EQUIPA')),
  CONSTRAINT chk_whatsapp_envio_estado CHECK (estado IN ('ENVIADO','FALHOU','SEM_NUMERO','NUMERO_INVALIDO',
                                                         'DUPLICADO','INATIVO','NAO_CONFIGURADO'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 5) Estado (só leitura): esperado tabelas = 4, fks = 5, checks = 8,
--    fk_micro_ciclo_set_null = 1.
-- =====================================================================
SELECT
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('whatsapp_config','whatsapp_config_historico',
                         'whatsapp_destinatario','whatsapp_envio')) AS tabelas,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('whatsapp_config','whatsapp_config_historico',
                         'whatsapp_destinatario','whatsapp_envio')) AS fks,
  (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('whatsapp_config','whatsapp_config_historico',
                         'whatsapp_destinatario','whatsapp_envio')) AS checks,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_envio'
      AND CONSTRAINT_NAME = 'fk_whatsapp_envio_micro_ciclo' AND DELETE_RULE = 'SET NULL') AS fk_micro_ciclo_set_null;

-- =====================================================================
-- 6) Diagnóstico (opcional, só leitura) - correr à mão depois de aplicar
-- =====================================================================
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%';
--    -- 4 linhas, InnoDB, utf8mb4_uca1400_ai_ci
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%'
--  ORDER BY TABLE_NAME, ORDINAL_POSITION;
--    -- config 4, config_historico 5, destinatario 6, envio 14 colunas
-- SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE
--   FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%'
--  ORDER BY TABLE_NAME, CONSTRAINT_NAME;
--    -- 5 FKs; SET NULL só em fk_whatsapp_envio_micro_ciclo, as outras RESTRICT
-- SELECT TABLE_NAME, CONSTRAINT_NAME, CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%';
--    -- 8 CHECK
-- SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%'
--  ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX;
--    -- uq_whatsapp_destinatario NON_UNIQUE = 0 (tenant_id, tipo, id_referencia)
-- SELECT (SELECT COUNT(*) FROM micro_ciclo) AS micro_ciclos,
--        (SELECT COUNT(*) FROM utilizadores) AS utilizadores;
--    -- iguais antes e depois de aplicar
-- Se um FOREIGN KEY falhar com errno 150: SHOW ENGINE INNODB STATUS
-- (LATEST FOREIGN KEY ERROR).
