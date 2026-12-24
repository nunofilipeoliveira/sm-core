-- =====================================================================
-- SM-CORE | WhatsApp: contactos próprios de um atleta numa equipa
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS de MariaDB; não é MySQL).
-- Melhoria: notificacoes-whatsapp v3.1 (desenho
-- .melhorias/notificacoes-whatsapp/02-desenho.md, secção "v3.1 · 3",
-- tarefa DBA-31-1).
-- Depende da V25 (whatsapp_destinatario com contacto_atleta; o passo 0
-- pára o script se faltar). V1-V25 não mudam.
--
-- Objetivo:
--   - Guardar, por atleta de uma entrada EQUIPA de whatsapp_destinatario,
--     uma escolha própria de contactos (Atleta / Pai / Mãe, pelo menos
--     um) que SUBSTITUI a da equipa só para esse atleta (D31-1). Sem linha
--     = segue a equipa. Guarda só a última alteração (D31-10).
--
-- O que cria (1 tabela nova, nenhuma alterada; InnoDB,
-- utf8mb4_uca1400_ai_ci, como V24):
--   whatsapp_destinatario_membro (filha de whatsapp_destinatario; SEM
--     tenant_id, o tenant vem do join a whatsapp_destinatario.tenant_id)
--     - id                       INT(11)    NOT NULL AUTO_INCREMENT, PK
--     - id_destinatario          INT(11)    NOT NULL
--     - id_jogador               INT(11)    NOT NULL (jogador.id, SEM FK: D31-5)
--     - contacto_atleta          VARCHAR(1) NOT NULL DEFAULT '1'
--     - contacto_pai             VARCHAR(1) NOT NULL DEFAULT '0'
--     - contacto_mae             VARCHAR(1) NOT NULL DEFAULT '0'
--     - data_alteracao           DATETIME   NOT NULL
--     - id_utilizador_alteracao  INT(11)    NOT NULL
--     - uq_whatsapp_destinatario_membro (id_destinatario, id_jogador)
--       (serve também de índice à FK de id_destinatario)
--     - idx_whatsapp_destinatario_membro_utilizador (id_utilizador_alteracao)
--     - fk_whatsapp_destinatario_membro_destinatario
--         -> whatsapp_destinatario(id) ON DELETE CASCADE
--     - fk_whatsapp_destinatario_membro_utilizador
--         -> utilizadores(id) (RESTRICT)
--     - chk_whatsapp_destinatario_membro_jogador (id_jogador > 0)
--     - chk_whatsapp_destinatario_membro_contactos ('0'/'1' e pelo menos
--       uma '1'; igual à V25)
--   Total: 1 tabela, 8 colunas, 1 único, 1 índice, 2 FKs, 2 CHECKs.
--   "Só em entradas EQUIPA" é garantido pelo backend (uma CHECK não vê
--   outra tabela).
--
-- Verificações (feitas no dump .claude/docs/schema-testes.sql e na
-- V24/V25; NÃO na BD viva):
--   - utilizadores.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB
--     (utf8mb3; o charset não conta numa FK de inteiros, como V24/V25).
--   - jogador.id: int(11) NOT NULL AUTO_INCREMENT (sem FK para ele).
--   - whatsapp_destinatario.id: INT(11) NOT NULL AUTO_INCREMENT, PK,
--     InnoDB (V24; não está no dump; a V25 não altera o id).
--   - Nomes da tabela e das constraints novas: nenhum existe em V1-V25.
--
-- QUERIES DE VERIFICAÇÃO (só leitura; correr à mão ANTES de aplicar e
-- guardar o resultado para comparar DEPOIS):
-- CHECKSUM TABLE whatsapp_destinatario, jogador, staff;
--    -- iguais antes e depois (nenhuma linha existente é tocada)
-- SELECT COUNT(*) FROM whatsapp_destinatario;
--    -- igual antes e depois
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro';
--    -- esperado: 0 linhas (se houver, o IF NOT EXISTS ignorava-a em silêncio)
-- SELECT CONSTRAINT_NAME, TABLE_NAME FROM information_schema.TABLE_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE()
--    AND CONSTRAINT_NAME LIKE '%whatsapp_destinatario_membro%';
--    -- esperado: 0 linhas
-- SELECT @@version;   -- 11.8.x
--
-- Impacto nos dados existentes:
--   Nenhum. Sem INSERT/UPDATE/DELETE. Não toca em jogador, staff,
--   jogador_historico, staff_historico nem nas linhas de
--   whatsapp_destinatario. A tabela nova fica vazia.
--   - Backend v3: inerte (não lê a tabela nova).
--   - FK com CASCADE: a partir daqui, apagar uma entrada de
--     whatsapp_destinatario apaga as suas exceções (desejado; o
--     removeDestinatario atual não muda).
--   - FK para utilizadores: um utilizadores.id que tenha gravado uma
--     exceção deixa de poder ser apagado (RESTRICT), como V24/V25.
--   Locks: tabela nova e vazia, sem cópia de dados; criar as FKs toma um
--   lock de metadados curto em whatsapp_destinatario e utilizadores
--   (espera por transações abertas nelas).
--
-- Idempotência:
--   CREATE TABLE IF NOT EXISTS, com FKs, índices e CHECKs dentro do CREATE
--   (como a V24). Correr duas vezes não dá erro. Atenção: se a tabela já
--   existir com outra definição, o IF NOT EXISTS ignora-a em silêncio
--   (ver o SELECT de estado e o diagnóstico no fim).
--   NÃO TESTADO: o agente não executa scripts. A DBA-31-2 (correr duas
--   vezes no schema de testes) fica para o dono.
--
-- Ordem de aplicação:
--   DEPOIS da V25 e ANTES do backend v3.1 do WhatsApp; o frontend v3.1 vai
--   depois do backend (V26 -> backend v3.1 -> frontend v3.1). Sem a V26, o
--   backend v3.1 dá 500 na página WhatsApp e a publicação deixa de enviar,
--   com erro só no log da thread whatsapp-envio. Primeiro no schema de
--   testes, depois em produção. Pode ir sozinha: é inerte para o backend v3.
--
-- Reversão (manual, só pelo dono, e só DEPOIS de repor o backend v3;
-- perde as escolhas próprias dos atletas; os agentes nunca fazem DROP):
--   DROP TABLE whatsapp_destinatario_membro;
--   (nenhuma outra tabela a referencia; as FKs saem com ela)
-- =====================================================================

SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: V25 aplicada NESTE schema (whatsapp_destinatario
--    InnoDB com a coluna contacto_atleta) e utilizadores InnoDB
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V26_requer_V25' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes do CREATE.
-- shortcut: tabela inexistente em vez de SIGNAL, porque SIGNAL fora de um
-- bloco BEGIN...END exige mudar o DELIMITER no cliente (como a V24/V25).
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.TABLES t
     JOIN information_schema.COLUMNS c
       ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
    WHERE t.TABLE_SCHEMA = DATABASE()
      AND t.TABLE_NAME = 'whatsapp_destinatario'
      AND t.ENGINE = 'InnoDB'
      AND c.COLUMN_NAME = 'contacto_atleta') = 1
  AND
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'utilizadores'
      AND ENGINE = 'InnoDB') = 1,
  'DO 0',
  'SELECT 1 FROM ERRO_V26_requer_V25');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) whatsapp_destinatario_membro
-- =====================================================================
CREATE TABLE IF NOT EXISTS whatsapp_destinatario_membro (
  id                      INT(11)    NOT NULL AUTO_INCREMENT,
  id_destinatario         INT(11)    NOT NULL COMMENT 'whatsapp_destinatario.id (só entradas EQUIPA, garantido pelo backend)',
  id_jogador              INT(11)    NOT NULL COMMENT 'jogador.id (sem FK)',
  contacto_atleta         VARCHAR(1) NOT NULL DEFAULT '1' COMMENT '1 envia ao telemovel do jogador / 0 não',
  contacto_pai            VARCHAR(1) NOT NULL DEFAULT '0' COMMENT '1 envia ao pai_telemovel / 0 não',
  contacto_mae            VARCHAR(1) NOT NULL DEFAULT '0' COMMENT '1 envia ao mae_telemovel / 0 não',
  data_alteracao          DATETIME   NOT NULL COMMENT 'Última gravação da escolha própria',
  id_utilizador_alteracao INT(11)    NOT NULL COMMENT 'utilizadores.id (quem gravou por último)',
  PRIMARY KEY (id),
  UNIQUE KEY uq_whatsapp_destinatario_membro (id_destinatario, id_jogador),
  KEY idx_whatsapp_destinatario_membro_utilizador (id_utilizador_alteracao),
  CONSTRAINT fk_whatsapp_destinatario_membro_destinatario FOREIGN KEY (id_destinatario) REFERENCES whatsapp_destinatario (id) ON DELETE CASCADE,
  CONSTRAINT fk_whatsapp_destinatario_membro_utilizador FOREIGN KEY (id_utilizador_alteracao) REFERENCES utilizadores (id),
  CONSTRAINT chk_whatsapp_destinatario_membro_jogador CHECK (id_jogador > 0),
  CONSTRAINT chk_whatsapp_destinatario_membro_contactos CHECK (contacto_atleta IN ('0','1') AND contacto_pai IN ('0','1') AND contacto_mae IN ('0','1')
                                                               AND (contacto_atleta = '1' OR contacto_pai = '1' OR contacto_mae = '1'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 2) Estado (só leitura): esperado tabela = 1, fks = 2, fk_cascade = 1,
--    fk_restrict = 1, checks = 2, unicos = 1, indice = 1, linhas = 0
--    (linhas = 0 logo a seguir a aplicar, antes do frontend v3.1).
-- =====================================================================
SELECT
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro') AS tabela,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro'
      AND CONSTRAINT_NAME IN ('fk_whatsapp_destinatario_membro_destinatario',
                              'fk_whatsapp_destinatario_membro_utilizador')) AS fks,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro'
      AND CONSTRAINT_NAME = 'fk_whatsapp_destinatario_membro_destinatario'
      AND REFERENCED_TABLE_NAME = 'whatsapp_destinatario'
      AND DELETE_RULE = 'CASCADE') AS fk_cascade,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro'
      AND CONSTRAINT_NAME = 'fk_whatsapp_destinatario_membro_utilizador'
      AND REFERENCED_TABLE_NAME = 'utilizadores'
      AND DELETE_RULE = 'RESTRICT') AS fk_restrict,
  (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro'
      AND CONSTRAINT_NAME IN ('chk_whatsapp_destinatario_membro_jogador',
                              'chk_whatsapp_destinatario_membro_contactos')) AS checks,
  (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro'
      AND CONSTRAINT_NAME = 'uq_whatsapp_destinatario_membro'
      AND CONSTRAINT_TYPE = 'UNIQUE') AS unicos,
  (SELECT COUNT(DISTINCT INDEX_NAME) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro'
      AND INDEX_NAME = 'idx_whatsapp_destinatario_membro_utilizador') AS indice,
  (SELECT COUNT(*) FROM whatsapp_destinatario_membro) AS linhas;

-- =====================================================================
-- 3) Diagnóstico (opcional, só leitura) - correr à mão depois de aplicar
-- =====================================================================
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro';
--    -- 1 linha, InnoDB, utf8mb4_uca1400_ai_ci
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro'
--  ORDER BY ORDINAL_POSITION;
--    -- 8 colunas, todas NO; contacto_*: varchar(1) com '1'/'0'/'0'
--    -- (o COLUMN_DEFAULT de um varchar aparece entre plicas em MariaDB);
--    -- id com auto_increment
-- SELECT INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro'
--  ORDER BY INDEX_NAME, SEQ_IN_INDEX;
--    -- PRIMARY (id); uq_whatsapp_destinatario_membro NON_UNIQUE = 0
--    --   (id_destinatario, id_jogador); idx_whatsapp_destinatario_membro_utilizador
--    -- (nenhum índice extra para a FK de id_destinatario: usa o único)
-- SELECT CONSTRAINT_NAME, CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario_membro';
--    -- 2 CHECK
-- SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE
--   FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%'
--  ORDER BY TABLE_NAME, CONSTRAINT_NAME;
--    -- 8 FKs (5 da V24 + 1 da V25 + 2 desta); CASCADE só em
--    --   fk_whatsapp_destinatario_membro_destinatario
-- CHECKSUM TABLE whatsapp_destinatario, jogador, staff;
-- SELECT COUNT(*) FROM whatsapp_destinatario;
--    -- iguais aos valores guardados antes de aplicar
-- Se um FOREIGN KEY falhar com errno 150: SHOW ENGINE INNODB STATUS
-- (LATEST FOREIGN KEY ERROR).
