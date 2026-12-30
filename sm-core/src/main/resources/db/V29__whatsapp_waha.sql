-- =====================================================================
-- SM-CORE | WhatsApp por WAHA: sessões e mensagens de teste
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS e coluna gerada PERSISTENT
-- de MariaDB; não é MySQL).
-- Melhoria: whatsapp-waha (desenho .melhorias/whatsapp-waha/02-desenho.md
-- v1.1, secção 3, tarefa dba-1).
-- Não depende da V24-V28 (não toca nas tabelas whatsapp_*). V1-V28 não mudam.
--
-- Objetivo:
--   - Registar as sessões WAHA criadas pela aplicação, por clube (nome da
--     sessão gerado, número indicado, número/nome ligado, último estado
--     visto, quem criou/alterou/removeu). Remover = estado '0' (nunca se
--     apaga a linha).
--   - Registar cada mensagem de teste enviada por uma sessão, só com o
--     número mascarado, o início do texto saneado e o estado de receção
--     (ACK) recebido pelo webhook.
--   A URL, a chave API e o segredo do webhook da WAHA NUNCA vão para a BD
--   (ficam nas variáveis de ambiente do servidor).
--
-- O que cria (2 tabelas novas, nenhuma alterada; InnoDB,
-- utf8mb4_uca1400_ai_ci, como V24):
--   waha_sessao (raiz, com tenant_id; sem FK de tenant: não há tabela de tenants)
--     - nome_sessao_ativa: coluna gerada PERSISTENT = nome_sessao se
--       estado = '1', senão NULL
--     - uq_waha_sessao_ativa (nome_sessao_ativa): um nome de sessão só pode
--       estar ativo num registo (vários NULL permitidos, por isso os
--       removidos não bloqueiam "Recriar")
--     - idx_waha_sessao_tenant (tenant_id, estado)
--     - fk_waha_sessao_utilizador_criacao   -> utilizadores(id)
--     - fk_waha_sessao_utilizador_alteracao -> utilizadores(id)
--     - fk_waha_sessao_utilizador_remocao   -> utilizadores(id)
--     - chk_waha_sessao_estado
--   waha_teste (filha de waha_sessao, sem tenant_id: herda pelo join)
--     - idx_waha_teste_mensagem (id_sessao, id_mensagem): procura do
--       webhook; serve também de índice à FK de id_sessao
--     - idx_waha_teste_data (data_envio)
--     - fk_waha_teste_sessao    -> waha_sessao(id)
--     - fk_waha_teste_utilizador -> utilizadores(id)
--     - chk_waha_teste_estado
--   Total: 2 tabelas, 5 FKs (todas RESTRICT), 2 CHECKs, 1 índice único
--   (além das PK).
--
-- Verificações (feitas no dump .claude/docs/schema-testes.sql, MariaDB
-- 11.8.6; NÃO na BD viva):
--   - utilizadores.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB,
--     utf8mb3 (o charset não conta numa FK de inteiros, como V24).
--   - Nenhuma tabela waha* no dump nem em V1-V28.
--
-- QUERIES DE VERIFICAÇÃO (só leitura; correr à mão ANTES de aplicar):
-- SELECT TABLE_NAME, ENGINE FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores';
--    -- 1 linha, InnoDB
-- SELECT COLUMN_TYPE, COLUMN_KEY FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores' AND COLUMN_NAME = 'id';
--    -- int(11) PRI
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'waha%';
--    -- esperado: 0 linhas (se houver, o IF NOT EXISTS ignorava-as em silêncio)
-- SELECT CONSTRAINT_NAME, TABLE_NAME FROM information_schema.TABLE_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME LIKE '%waha%';
--    -- esperado: 0 linhas (nomes de constraints são únicos no schema)
-- SELECT @@version;   -- 11.8.x
--
-- Impacto nos dados existentes:
--   Nenhum. Sem INSERT/UPDATE/DELETE. Não altera utilizadores nem as
--   tabelas whatsapp_*: utilizadores só passa a ser referida por FKs
--   novas. As tabelas novas ficam vazias; o backend atual não as lê.
--   Efeito das FKs novas (só quando houver linhas): um utilizadores.id
--   que criou, alterou ou removeu uma sessão, ou enviou um teste, deixa de
--   poder ser apagado (RESTRICT, como V24). Uma waha_sessao com testes
--   também não se apaga (as sessões só se marcam removidas).
--   Locks: criar FKs para utilizadores toma um lock de metadados curto
--   nessa tabela (espera por transações abertas nela). Tabelas novas e
--   vazias: sem cópia de dados.
--
-- Dados pessoais: waha_sessao guarda o número completo da sessão do clube
--   (é o número do próprio clube, mostrado ao super-utilizador). waha_teste
--   guarda só o número mascarado do destinatário (9******78), os 30
--   primeiros caracteres do texto já saneados pelo backend e só o segmento
--   final do id da mensagem (sem o número). Sem limpeza automática.
--
-- Idempotência:
--   CREATE TABLE IF NOT EXISTS, com FKs, índices e CHECKs dentro do CREATE
--   (como V24); waha_sessao antes de waha_teste. Correr duas vezes não dá
--   erro. Atenção: se uma tabela já existir com outra definição, o IF NOT
--   EXISTS ignora-a em silêncio (ver o SELECT de estado e o diagnóstico).
--   NÃO TESTADO: o agente não executa scripts. Correr duas vezes no schema
--   de testes fica para o dono.
--
-- Ordem de aplicação:
--   DEPOIS da V28 e ANTES do backend da WAHA (sem a V29 só as rotas novas
--   da WAHA dão erro 500). Primeiro no schema de testes, depois em
--   produção. Pode ir sozinha: é inerte para o backend atual.
--
-- Reversão (manual, só pelo dono, e só DEPOIS de repor um backend
-- anterior; perde o registo de sessões e de testes; as sessões criadas
-- ficam na WAHA e apagam-se no painel da WAHA):
--   DROP TABLE waha_teste;
--   DROP TABLE waha_sessao;
--   (por esta ordem: waha_teste referencia waha_sessao)
-- =====================================================================

SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: utilizadores InnoDB com id int(11) PK
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V29_requer_utilizadores' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes de qualquer CREATE.
-- shortcut: tabela inexistente em vez de SIGNAL, porque SIGNAL fora de um
-- bloco BEGIN...END exige mudar o DELIMITER no cliente (como a V24).
SET @sql = IF(
  (SELECT COUNT(*)
     FROM information_schema.TABLES t
     JOIN information_schema.COLUMNS c
       ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
    WHERE t.TABLE_SCHEMA = DATABASE()
      AND t.TABLE_NAME = 'utilizadores'
      AND t.ENGINE = 'InnoDB'
      AND c.COLUMN_NAME = 'id'
      AND c.COLUMN_TYPE = 'int(11)'
      AND c.COLUMN_KEY = 'PRI') = 1,
  'DO 0',
  'SELECT 1 FROM ERRO_V29_requer_utilizadores');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) waha_sessao
-- =====================================================================
-- nome_sessao e nome_sessao_ativa em utf8mb4_bin: o nome da WAHA compara-se
-- byte a byte (sm3_9f2c41ab <> SM3_9F2C41AB).
-- Sem CHECK em ultimo_estado: a WAHA pode acrescentar estados.
CREATE TABLE IF NOT EXISTS waha_sessao (
  id                      INT(11)      NOT NULL AUTO_INCREMENT,
  tenant_id               INT(11)      NOT NULL COMMENT 'Clube (sem FK: não há tabela de tenants)',
  nome_sessao             VARCHAR(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT 'Nome gerado na WAHA (sm<tenant>_<8 hex>)',
  numero_indicado         VARCHAR(12)  NOT NULL COMMENT '351 + 9 dígitos',
  numero_ligado           VARCHAR(20)  NULL DEFAULT NULL COMMENT 'Dígitos de me.id (@c.us); NULL se desconhecido',
  nome_ligado             VARCHAR(100) NULL DEFAULT NULL COMMENT 'me.pushName',
  ultimo_estado           VARCHAR(30)  NULL DEFAULT NULL COMMENT 'Último estado visto: STOPPED / STARTING / SCAN_QR_CODE / WORKING / FAILED / NAO_EXISTE / outros',
  data_estado             DATETIME     NULL DEFAULT NULL COMMENT 'Quando ultimo_estado mudou',
  data_ligacao            DATETIME     NULL DEFAULT NULL COMMENT 'Última vez visto WORKING',
  estado                  VARCHAR(1)   NOT NULL DEFAULT '1' COMMENT '1 ativo / 0 removido',
  nome_sessao_ativa       VARCHAR(64)  CHARACTER SET utf8mb4 COLLATE utf8mb4_bin
                          AS (IF(estado = '1', nome_sessao, NULL)) PERSISTENT COMMENT 'Gerada: só para a unicidade do nome ativo',
  datacriacao             DATETIME     NOT NULL,
  id_utilizador_criacao   INT(11)      NOT NULL COMMENT 'utilizadores.id',
  data_alteracao          DATETIME     NULL DEFAULT NULL COMMENT 'Última ação de gestão',
  id_utilizador_alteracao INT(11)      NULL DEFAULT NULL COMMENT 'utilizadores.id',
  data_remocao            DATETIME     NULL DEFAULT NULL,
  id_utilizador_remocao   INT(11)      NULL DEFAULT NULL COMMENT 'utilizadores.id',
  PRIMARY KEY (id),
  UNIQUE KEY uq_waha_sessao_ativa (nome_sessao_ativa),
  KEY idx_waha_sessao_tenant (tenant_id, estado),
  KEY idx_waha_sessao_utilizador_criacao (id_utilizador_criacao),
  KEY idx_waha_sessao_utilizador_alteracao (id_utilizador_alteracao),
  KEY idx_waha_sessao_utilizador_remocao (id_utilizador_remocao),
  CONSTRAINT fk_waha_sessao_utilizador_criacao FOREIGN KEY (id_utilizador_criacao) REFERENCES utilizadores (id),
  CONSTRAINT fk_waha_sessao_utilizador_alteracao FOREIGN KEY (id_utilizador_alteracao) REFERENCES utilizadores (id),
  CONSTRAINT fk_waha_sessao_utilizador_remocao FOREIGN KEY (id_utilizador_remocao) REFERENCES utilizadores (id),
  CONSTRAINT chk_waha_sessao_estado CHECK (estado IN ('0','1'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 2) waha_teste
-- =====================================================================
CREATE TABLE IF NOT EXISTS waha_teste (
  id               INT(11)      NOT NULL AUTO_INCREMENT,
  id_sessao        INT(11)      NOT NULL COMMENT 'waha_sessao.id (o tenant vem daqui)',
  numero_mascarado VARCHAR(20)  NOT NULL COMMENT '9******78 (nunca o número completo)',
  tamanho_texto    SMALLINT     NOT NULL COMMENT 'Tamanho do texto em code points',
  inicio_texto     VARCHAR(30)  NULL DEFAULT NULL COMMENT '30 primeiros code points, 9+ dígitos trocados por ***',
  estado           VARCHAR(20)  NOT NULL COMMENT 'A_ENVIAR / ENVIADO / ENTREGUE / LIDO / FALHOU / SEM_WHATSAPP',
  id_mensagem      VARCHAR(128) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL DEFAULT NULL COMMENT 'Segmento final do id WAHA (sem o número); NULL se não enviado',
  erro             VARCHAR(255) NULL DEFAULT NULL COMMENT 'Saneado (sem números)',
  id_utilizador    INT(11)      NOT NULL COMMENT 'utilizadores.id (quem pediu o teste)',
  data_envio       DATETIME     NOT NULL COMMENT 'Momento do pedido',
  data_enviado     DATETIME     NULL DEFAULT NULL COMMENT 'ACK 1 (ou primeiro estado >= 1)',
  data_entregue    DATETIME     NULL DEFAULT NULL COMMENT 'ACK 2',
  data_lido        DATETIME     NULL DEFAULT NULL COMMENT 'ACK 3/4',
  PRIMARY KEY (id),
  KEY idx_waha_teste_mensagem (id_sessao, id_mensagem),
  KEY idx_waha_teste_data (data_envio),
  KEY idx_waha_teste_utilizador (id_utilizador),
  CONSTRAINT fk_waha_teste_sessao FOREIGN KEY (id_sessao) REFERENCES waha_sessao (id),
  CONSTRAINT fk_waha_teste_utilizador FOREIGN KEY (id_utilizador) REFERENCES utilizadores (id),
  CONSTRAINT chk_waha_teste_estado CHECK (estado IN ('A_ENVIAR','ENVIADO','ENTREGUE','LIDO','FALHOU','SEM_WHATSAPP'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 3) Estado (só leitura): esperado tabelas = 2, fks = 5, checks = 2,
--    unicos = 1, linhas_sessao = 0, linhas_teste = 0 (na 1.ª aplicação).
-- =====================================================================
SELECT
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('waha_sessao','waha_teste')) AS tabelas,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('waha_sessao','waha_teste')) AS fks,
  (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('waha_sessao','waha_teste')) AS checks,
  (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('waha_sessao','waha_teste')
      AND CONSTRAINT_TYPE = 'UNIQUE') AS unicos,
  (SELECT COUNT(*) FROM waha_sessao) AS linhas_sessao,
  (SELECT COUNT(*) FROM waha_teste) AS linhas_teste;

-- =====================================================================
-- 4) Diagnóstico (opcional, só leitura) - correr à mão depois de aplicar
-- =====================================================================
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'waha%';
--    -- 2 linhas, InnoDB, utf8mb4_uca1400_ai_ci
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, COLLATION_NAME, IS_NULLABLE,
--        COLUMN_DEFAULT, IS_GENERATED, GENERATION_EXPRESSION
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'waha%'
--  ORDER BY TABLE_NAME, ORDINAL_POSITION;
--    -- waha_sessao 17 colunas, waha_teste 13; nome_sessao, nome_sessao_ativa
--    -- e id_mensagem em utf8mb4_bin; nome_sessao_ativa IS_GENERATED = ALWAYS
-- SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE
--   FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'waha%'
--  ORDER BY TABLE_NAME, CONSTRAINT_NAME;
--    -- 5 FKs, todas RESTRICT
-- SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'waha%'
--  ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX;
--    -- uq_waha_sessao_ativa NON_UNIQUE = 0 (nome_sessao_ativa)
-- SELECT COUNT(*) FROM utilizadores;   -- igual antes e depois de aplicar
-- Se um FOREIGN KEY falhar com errno 150: SHOW ENGINE INNODB STATUS
-- (LATEST FOREIGN KEY ERROR).
--
-- Teste da unicidade (só no schema de testes; tudo desfeito no ROLLBACK;
-- trocar 1 por um utilizadores.id existente):
-- START TRANSACTION;
-- INSERT INTO waha_sessao (tenant_id, nome_sessao, numero_indicado, datacriacao, id_utilizador_criacao)
--   VALUES (3, 'sm3_teste000', '351900000000', NOW(), 1);
-- INSERT INTO waha_sessao (tenant_id, nome_sessao, numero_indicado, datacriacao, id_utilizador_criacao)
--   VALUES (3, 'sm3_teste000', '351900000000', NOW(), 1);
--    -- esperado: erro 1062 Duplicate entry ... uq_waha_sessao_ativa
-- INSERT INTO waha_sessao (tenant_id, nome_sessao, numero_indicado, estado, datacriacao, id_utilizador_criacao)
--   VALUES (3, 'sm3_teste000', '351900000000', '0', NOW(), 1);
--    -- esperado: passa (removido -> nome_sessao_ativa NULL)
-- ROLLBACK;
