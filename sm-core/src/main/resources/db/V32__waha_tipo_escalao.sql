-- =====================================================================
-- SM-CORE | WhatsApp por WAHA: escolha das equipas (escalões) cujos avisos
-- de staff vão aos treinadores
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS de MariaDB; não é MySQL).
-- Melhoria: whatsapp-waha-equipas-treinadores (desenho
-- .melhorias/whatsapp-waha-equipas-treinadores/02-desenho.md v1.0, secção 5,
-- tarefa dba-1; opção A aprovada pelo dono: por escalão).
-- Depende da V30 (waha_tipo). V1-V31 não mudam.
--
-- Objetivo:
--   Nos 6 tipos de staff (AUSENCIA_*, INDISPONIBILIDADE_*), com
--   waha_tipo.staff_treinadores = '1', guardar os escalões cujos avisos vão
--   aos treinadores. Por escalão (escalao.id), não por escalao_epoca, para a
--   escolha sobreviver à mudança de época.
--   Sem linhas para um tipo = todas as equipas (o comportamento de hoje).
--   Sem DML: a tabela fica vazia.
--
-- O que cria (1 tabela nova; InnoDB, utf8mb4_uca1400_ai_ci, como V29/V30):
--   waha_tipo_escalao (filha de waha_tipo, sem tenant_id: herda pelo join
--   waha_tipo.tenant_id; escalao não tem tenant_id e pode ser partilhado)
--     - PRIMARY KEY (id_tipo, id_escalao)
--     - idx_waha_tipo_escalao_escalao (id_escalao): índice da FK
--     - fk_waha_tipo_escalao_tipo    -> waha_tipo(id)  (RESTRICT)
--     - fk_waha_tipo_escalao_escalao -> escalao(id)    (RESTRICT)
--   Total: 1 tabela, 2 FKs, 0 CHECKs, 0 índices únicos (além da PK).
--
-- Verificações (dump .claude/docs/schema-testes.sql, MariaDB 11.8.6, de
-- 2026-11-12, anterior à V29; NÃO na BD viva):
--   - escalao.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB, utf8mb3 (o
--     charset não conta numa FK de inteiros, como V29/V30).
--   - waha_tipo.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB (pela V30,
--     não pelo dump; a pré-condição 0 confirma-o ao aplicar).
--   - Nenhuma tabela waha_tipo_escalao em V1-V31 nem no dump.
--
-- QUERIES DE VERIFICAÇÃO (só leitura; correr à mão ANTES de aplicar):
-- SELECT TABLE_NAME, ENGINE FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('waha_tipo','escalao');
--    -- 2 linhas, InnoDB
-- SELECT TABLE_NAME, COLUMN_TYPE, COLUMN_KEY FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('waha_tipo','escalao')
--    AND COLUMN_NAME = 'id';
--    -- 2 linhas, int(11) PRI
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'waha_tipo_escalao';
--    -- esperado: 0 linhas (se houver, o IF NOT EXISTS ignorava-a em silêncio)
-- SELECT CONSTRAINT_NAME, TABLE_NAME FROM information_schema.TABLE_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND CONSTRAINT_NAME LIKE 'fk_waha_tipo_escalao%';
--    -- esperado: 0 linhas (nomes de constraints são únicos no schema)
--
-- Impacto nos dados existentes:
--   Nenhum. Sem INSERT/UPDATE/DELETE. Não altera tabelas existentes:
--   waha_tipo e escalao só passam a ser referidas por FKs novas. A tabela
--   nova fica vazia (= todas as equipas); o backend atual não a lê.
--   Efeito das FKs (só quando houver linhas): um escalao escolhido deixa de
--   poder ser apagado; uma linha de waha_tipo com escolhas também (ninguém
--   apaga waha_tipo hoje).
--   Locks: criar as FKs toma um lock de metadados curto em waha_tipo e
--   escalao (espera por transações abertas nelas). Tabela nova e vazia: sem
--   cópia de dados.
--
-- Idempotência:
--   Pré-condição só de leitura + CREATE TABLE IF NOT EXISTS com PK, índice e
--   FKs dentro do CREATE (como V30). Correr duas vezes não dá erro. Atenção:
--   se a tabela já existir com outra definição, é ignorada em silêncio (ver
--   o SELECT de estado e o diagnóstico).
--   NÃO TESTADO: o agente não executa scripts. Correr duas vezes no schema
--   de testes fica para o dono.
--
-- Ordem de aplicação:
--   DEPOIS da V30 e ANTES do backend desta melhoria (sem a V32,
--   getWahaNotificacoes e setWahaTipo dão 500 e os avisos WhatsApp de staff
--   não são agendados; a gravação das ausências/indisponibilidades não é
--   afetada). Primeiro no schema de testes, depois em produção. Pode ir
--   sozinha: é inerte para o backend atual.
--
-- Reversão (manual, só pelo dono, e só DEPOIS de repor o backend anterior;
-- perde as escolhas e volta "todas as equipas"):
--   DROP TABLE waha_tipo_escalao;
-- =====================================================================

SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: waha_tipo e escalao InnoDB com id int(11) PK
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V32_requer_waha_tipo_e_escalao' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes do CREATE.
-- shortcut: tabela inexistente em vez de SIGNAL, porque SIGNAL fora de um
-- bloco BEGIN...END exige mudar o DELIMITER no cliente (como V29/V30).
SET @sql = IF(
  (SELECT COUNT(*)
     FROM information_schema.TABLES t
     JOIN information_schema.COLUMNS c
       ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
    WHERE t.TABLE_SCHEMA = DATABASE()
      AND t.TABLE_NAME IN ('waha_tipo','escalao')
      AND t.ENGINE = 'InnoDB'
      AND c.COLUMN_NAME = 'id'
      AND c.COLUMN_TYPE = 'int(11)'
      AND c.COLUMN_KEY = 'PRI') = 2,
  'DO 0',
  'SELECT 1 FROM ERRO_V32_requer_waha_tipo_e_escalao');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) waha_tipo_escalao
-- =====================================================================
CREATE TABLE IF NOT EXISTS waha_tipo_escalao (
  id_tipo    INT(11) NOT NULL COMMENT 'waha_tipo.id (o tenant vem daqui)',
  id_escalao INT(11) NOT NULL COMMENT 'escalao.id',
  PRIMARY KEY (id_tipo, id_escalao),
  KEY idx_waha_tipo_escalao_escalao (id_escalao),
  CONSTRAINT fk_waha_tipo_escalao_tipo FOREIGN KEY (id_tipo) REFERENCES waha_tipo (id),
  CONSTRAINT fk_waha_tipo_escalao_escalao FOREIGN KEY (id_escalao) REFERENCES escalao (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci
  COMMENT='Tipos de staff: escalões cujos avisos vão aos treinadores; sem linhas = todos';

-- =====================================================================
-- 2) Estado (só leitura): esperado tabelas = 1, fks = 2, linhas = 0
--    (na 1.ª aplicação).
-- =====================================================================
SELECT
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'waha_tipo_escalao') AS tabelas,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'waha_tipo_escalao') AS fks,
  (SELECT COUNT(*) FROM waha_tipo_escalao) AS linhas;

-- =====================================================================
-- 3) Diagnóstico (opcional, só leitura) - correr à mão depois de aplicar
-- =====================================================================
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION, TABLE_COMMENT FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'waha_tipo_escalao';
--    -- 1 linha, InnoDB, utf8mb4_uca1400_ai_ci
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_KEY FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'waha_tipo_escalao'
--  ORDER BY ORDINAL_POSITION;
--    -- 2 linhas: id_tipo, id_escalao, int(11), NO, PRI
-- SELECT CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE, UPDATE_RULE
--   FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'waha_tipo_escalao';
--    -- 2 FKs (waha_tipo, escalao), RESTRICT
-- Se um FOREIGN KEY falhar com errno 150: SHOW ENGINE INNODB STATUS
-- (LATEST FOREIGN KEY ERROR).
--
-- Limitação da opção A (desenho §13.3): equipas do mesmo escalão na mesma
-- época não se distinguem. Esperado 0 linhas (o dono confirmou que não há
-- equipas A/B):
-- SELECT e.tenant_id, ee.id_epoca, ee.id_escalao, COUNT(*) AS equipas
--   FROM escalao_epoca ee JOIN epoca e ON e.id = ee.id_epoca
--  GROUP BY e.tenant_id, ee.id_epoca, ee.id_escalao
-- HAVING COUNT(*) > 1;
-- Equipas sem escalão na época ativa (não aparecem na escolha e, com escolha
-- ativa, os seus treinadores não recebem):
-- SELECT e.tenant_id, COUNT(*) AS equipas_sem_escalao
--   FROM escalao_epoca ee JOIN epoca e ON e.id = ee.id_epoca
--  WHERE e.estado = '1' AND ee.id_escalao IS NULL
--  GROUP BY e.tenant_id;
