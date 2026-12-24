-- =====================================================================
-- SM-CORE | WhatsApp: contactos por destinatário (Atleta / Pai / Mãe)
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS de MariaDB; não é MySQL).
-- Melhoria: notificacoes-whatsapp v3 (desenho
-- .melhorias/notificacoes-whatsapp/02-desenho.md, secção 3, tarefa DBA-1).
-- Depende da V24 (whatsapp_destinatario, whatsapp_envio; o passo 0 pára o
-- script se faltarem). V1-V24 não mudam.
--
-- Objetivo:
--   - Guardar, por entrada de destinatário (JOGADOR / EQUIPA), a que
--     contactos se envia: telemóvel do atleta, do pai e/ou da mãe, e quem
--     mudou essas opções por último e quando (Q31: só a última alteração).
--   - Guardar no registo de envios a que contacto foi cada tentativa
--     (ATLETA / PAI / MAE / STAFF). Continua a guardar só o número
--     mascarado.
--
-- O que cria (2 tabelas alteradas, nenhuma nova; as colunas herdam o
-- charset da tabela, utf8mb4_uca1400_ai_ci, da V24):
--   whatsapp_destinatario
--     - coluna contacto_atleta          VARCHAR(1) NOT NULL DEFAULT '1'
--     - coluna contacto_pai             VARCHAR(1) NOT NULL DEFAULT '0'
--     - coluna contacto_mae             VARCHAR(1) NOT NULL DEFAULT '0'
--     - coluna data_alteracao           DATETIME NULL DEFAULT NULL
--     - coluna id_utilizador_alteracao  INT(11)  NULL DEFAULT NULL
--     - índice idx_whatsapp_destinatario_utilizador_alteracao
--     - fk_whatsapp_destinatario_utilizador_alteracao -> utilizadores(id)
--     - chk_whatsapp_destinatario_contactos ('0'/'1' e pelo menos uma '1')
--   whatsapp_envio
--     - coluna contacto VARCHAR(10) NULL DEFAULT NULL
--     - chk_whatsapp_envio_contacto (NULL ou ATLETA/PAI/MAE/STAFF)
--   Total: 6 colunas, 1 índice, 1 FK, 2 CHECKs.
--   Sem alteração: uq_whatsapp_destinatario, chk_whatsapp_destinatario_tipo,
--   chk_whatsapp_destinatario_referencia, fk_whatsapp_destinatario_utilizador
--   e todas as constraints de whatsapp_envio da V24.
--
-- Verificações (feitas no dump .claude/docs/schema-testes.sql e na V24;
-- NÃO na BD viva):
--   - utilizadores.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB,
--     utf8mb3 (o charset não conta numa FK de inteiros, como na V24).
--   - whatsapp_destinatario / whatsapp_envio: InnoDB, criadas pela V24
--     (não estão no dump), sem as colunas novas.
--   - Nomes das constraints novas: nenhum existe em V1-V24.
--
-- QUERIES DE VERIFICAÇÃO (só leitura; correr à mão ANTES de aplicar e
-- guardar o resultado para comparar DEPOIS):
-- CHECKSUM TABLE jogador, staff;
--    -- iguais antes e depois (CA15: nenhuma ficha é tocada)
-- SELECT tipo, COUNT(*) FROM whatsapp_destinatario GROUP BY tipo;
-- SELECT COUNT(*) FROM whatsapp_envio;
--    -- contagens iguais antes e depois
-- SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND ((TABLE_NAME = 'whatsapp_destinatario'
--          AND COLUMN_NAME IN ('contacto_atleta','contacto_pai','contacto_mae',
--                              'data_alteracao','id_utilizador_alteracao'))
--      OR (TABLE_NAME = 'whatsapp_envio' AND COLUMN_NAME = 'contacto'));
--    -- esperado: 0 linhas (se houver, o IF NOT EXISTS ignorava-as em silêncio)
-- SELECT @@version;   -- 11.8.x
--
-- Impacto nos dados existentes:
--   Sem INSERT/UPDATE/DELETE. Não toca em jogador, staff,
--   jogador_historico nem staff_historico.
--   - whatsapp_destinatario: as linhas existentes ficam com
--     contacto_atleta='1', contacto_pai='0', contacto_mae='0' pelas
--     omissões = "só Atleta" (R19), e data_alteracao /
--     id_utilizador_alteracao NULL (nunca alteradas). Nas linhas STAFF as
--     opções ficam com a omissão e são ignoradas pelo backend. A CHECK
--     nova valida as linhas existentes ao ser criada e passa (1,0,0).
--   - whatsapp_envio: o registo existente fica com contacto NULL (lido
--     pelo backend v3 como Atleta/Staff pelo tipo_pessoa). Os testes
--     continuam com contacto NULL.
--   - Backend v2: inerte (os insert listam as colunas; as novas têm
--     omissão ou NULL; nenhuma leitura usa select *).
--   - FK nova: um utilizadores.id referido em id_utilizador_alteracao
--     deixa de poder ser apagado (RESTRICT), como as FKs da V24.
--   Locks: ADD COLUMN no fim é instantâneo; ADD INDEX é INPLACE; ADD
--   FOREIGN KEY e ADD CONSTRAINT CHECK podem copiar a tabela (bloqueiam
--   escritas durante a cópia; tabelas pequenas). Cada ALTER espera por
--   transações abertas na tabela (metadata lock); a FK toma um lock de
--   metadados curto em utilizadores. Aplicar fora das horas de uso.
--
-- Idempotência:
--   - colunas: ADD COLUMN IF NOT EXISTS;
--   - índice: ADD INDEX IF NOT EXISTS (MariaDB, como V11/V16);
--   - FK: só se não existir em information_schema.TABLE_CONSTRAINTS
--     (SQL dinâmico, como V5/V19);
--   - CHECKs: só se não existirem em information_schema.CHECK_CONSTRAINTS
--     (SQL dinâmico, como V8), sem depender de IF NOT EXISTS em
--     ADD CONSTRAINT ... CHECK.
--   Correr duas vezes não dá erro. Atenção: se uma coluna já existir com
--   outra definição, o IF NOT EXISTS ignora-a em silêncio (ver o
--   diagnóstico no fim).
--   NÃO TESTADO: o agente não executa scripts. A DBA-2 (correr duas vezes
--   no schema de testes) fica para o dono.
--
-- Ordem de aplicação:
--   DEPOIS da V24 e ANTES do backend v3 do WhatsApp (sem a V25, o backend
--   v3 dá 500 na página WhatsApp e a publicação deixa de enviar, com erro
--   só no log da thread whatsapp-envio). Primeiro no schema de testes,
--   depois em produção. Pode ir sozinha: é inerte para o backend v2.
--
-- Reversão (manual, só pelo dono, e só DEPOIS de repor o backend v2;
-- perde as opções Atleta/Pai/Mãe, quem as alterou e o contacto do
-- registo). Ordem: constraints, índice, colunas.
--   ALTER TABLE whatsapp_envio DROP CONSTRAINT chk_whatsapp_envio_contacto;
--   ALTER TABLE whatsapp_envio DROP COLUMN contacto;
--   ALTER TABLE whatsapp_destinatario DROP CONSTRAINT chk_whatsapp_destinatario_contactos;
--   ALTER TABLE whatsapp_destinatario DROP FOREIGN KEY fk_whatsapp_destinatario_utilizador_alteracao;
--   ALTER TABLE whatsapp_destinatario DROP INDEX idx_whatsapp_destinatario_utilizador_alteracao;
--   ALTER TABLE whatsapp_destinatario
--     DROP COLUMN id_utilizador_alteracao, DROP COLUMN data_alteracao,
--     DROP COLUMN contacto_mae, DROP COLUMN contacto_pai, DROP COLUMN contacto_atleta;
-- =====================================================================

SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: V24 aplicada NESTE schema (whatsapp_destinatario e
--    whatsapp_envio InnoDB)
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V25_requer_V24' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes de qualquer ALTER.
-- shortcut: tabela inexistente em vez de SIGNAL, porque SIGNAL fora de um
-- bloco BEGIN...END exige mudar o DELIMITER no cliente (como a V24).
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME IN ('whatsapp_destinatario','whatsapp_envio')
      AND ENGINE = 'InnoDB') = 2,
  'DO 0',
  'SELECT 1 FROM ERRO_V25_requer_V24');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) whatsapp_destinatario: colunas
-- =====================================================================
ALTER TABLE whatsapp_destinatario
  ADD COLUMN IF NOT EXISTS contacto_atleta VARCHAR(1) NOT NULL DEFAULT '1' COMMENT '1 envia ao telemovel do jogador / 0 não (ignorado em STAFF)',
  ADD COLUMN IF NOT EXISTS contacto_pai VARCHAR(1) NOT NULL DEFAULT '0' COMMENT '1 envia ao pai_telemovel / 0 não (ignorado em STAFF)',
  ADD COLUMN IF NOT EXISTS contacto_mae VARCHAR(1) NOT NULL DEFAULT '0' COMMENT '1 envia ao mae_telemovel / 0 não (ignorado em STAFF)',
  ADD COLUMN IF NOT EXISTS data_alteracao DATETIME NULL DEFAULT NULL COMMENT 'Última alteração das opções; NULL = nunca alteradas depois de criar',
  ADD COLUMN IF NOT EXISTS id_utilizador_alteracao INT(11) NULL DEFAULT NULL COMMENT 'utilizadores.id (quem alterou as opções por último)';

-- =====================================================================
-- 2) whatsapp_destinatario: índice (antes da FK, para a FK o usar)
-- =====================================================================
ALTER TABLE whatsapp_destinatario
  ADD INDEX IF NOT EXISTS idx_whatsapp_destinatario_utilizador_alteracao (id_utilizador_alteracao);

-- =====================================================================
-- 3) fk_whatsapp_destinatario_utilizador_alteracao (sem cascata)
-- =====================================================================
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME = 'whatsapp_destinatario'
      AND CONSTRAINT_NAME = 'fk_whatsapp_destinatario_utilizador_alteracao'
      AND CONSTRAINT_TYPE = 'FOREIGN KEY') = 0,
  'ALTER TABLE whatsapp_destinatario ADD CONSTRAINT fk_whatsapp_destinatario_utilizador_alteracao FOREIGN KEY (id_utilizador_alteracao) REFERENCES utilizadores (id)',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 4) chk_whatsapp_destinatario_contactos ('0'/'1', pelo menos uma '1')
-- =====================================================================
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME = 'whatsapp_destinatario'
      AND CONSTRAINT_NAME = 'chk_whatsapp_destinatario_contactos') = 0,
  'ALTER TABLE whatsapp_destinatario ADD CONSTRAINT chk_whatsapp_destinatario_contactos CHECK (contacto_atleta IN (''0'',''1'') AND contacto_pai IN (''0'',''1'') AND contacto_mae IN (''0'',''1'') AND (contacto_atleta = ''1'' OR contacto_pai = ''1'' OR contacto_mae = ''1''))',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 5) whatsapp_envio.contacto
-- =====================================================================
-- tipo_pessoa continua JOGADOR para Pai/Mãe (id_pessoa = jogador.id):
-- chk_whatsapp_envio_tipo_pessoa e chk_whatsapp_envio_estado não mudam.
ALTER TABLE whatsapp_envio
  ADD COLUMN IF NOT EXISTS contacto VARCHAR(10) NULL DEFAULT NULL COMMENT 'ATLETA / PAI / MAE / STAFF; NULL no teste e nas linhas anteriores à V25';

SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME = 'whatsapp_envio'
      AND CONSTRAINT_NAME = 'chk_whatsapp_envio_contacto') = 0,
  'ALTER TABLE whatsapp_envio ADD CONSTRAINT chk_whatsapp_envio_contacto CHECK (contacto IS NULL OR contacto IN (''ATLETA'',''PAI'',''MAE'',''STAFF''))',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 6) Estado (só leitura): esperado colunas = 6, indice = 1, fk = 1,
--    checks = 2, fk_restrict = 1 e, logo a seguir a aplicar (antes do
--    backend v3), destinatarios_nao_so_atleta = 0 e
--    envios_com_contacto = 0.
-- =====================================================================
SELECT
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND ((TABLE_NAME = 'whatsapp_destinatario'
            AND COLUMN_NAME IN ('contacto_atleta','contacto_pai','contacto_mae',
                                'data_alteracao','id_utilizador_alteracao'))
        OR (TABLE_NAME = 'whatsapp_envio' AND COLUMN_NAME = 'contacto'))) AS colunas,
  (SELECT COUNT(DISTINCT INDEX_NAME) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario'
      AND INDEX_NAME = 'idx_whatsapp_destinatario_utilizador_alteracao') AS indice,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario'
      AND CONSTRAINT_NAME = 'fk_whatsapp_destinatario_utilizador_alteracao'
      AND REFERENCED_TABLE_NAME = 'utilizadores') AS fk,
  (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND CONSTRAINT_NAME IN ('chk_whatsapp_destinatario_contactos',
                              'chk_whatsapp_envio_contacto')) AS checks,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'whatsapp_destinatario'
      AND CONSTRAINT_NAME = 'fk_whatsapp_destinatario_utilizador_alteracao'
      AND DELETE_RULE = 'RESTRICT') AS fk_restrict,
  (SELECT COUNT(*) FROM whatsapp_destinatario
    WHERE NOT (contacto_atleta = '1' AND contacto_pai = '0' AND contacto_mae = '0')) AS destinatarios_nao_so_atleta,
  (SELECT COUNT(*) FROM whatsapp_envio WHERE contacto IS NOT NULL) AS envios_com_contacto;

-- =====================================================================
-- 7) Diagnóstico (opcional, só leitura) - correr à mão depois de aplicar
-- =====================================================================
-- SELECT tipo, contacto_atleta, contacto_pai, contacto_mae, COUNT(*)
--   FROM whatsapp_destinatario GROUP BY 1,2,3,4;
--    -- logo após aplicar: só linhas 1,0,0 (uma por tipo existente)
-- CHECKSUM TABLE jogador, staff;
--    -- igual ao valor guardado antes de aplicar
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, COLLATION_NAME
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('whatsapp_destinatario','whatsapp_envio')
--  ORDER BY TABLE_NAME, ORDINAL_POSITION;
--    -- destinatario 11 colunas (contacto_*: varchar(1), NO, '1'/'0'/'0';
--    --   data_alteracao datetime YES NULL; id_utilizador_alteracao int(11) YES NULL);
--    -- envio 15 colunas (contacto varchar(10), YES, NULL)
--    -- (o COLUMN_DEFAULT de um varchar aparece entre plicas em MariaDB: '1')
-- SELECT TABLE_NAME, CONSTRAINT_NAME, CHECK_CLAUSE FROM information_schema.CHECK_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%';
--    -- 10 CHECK (8 da V24 + 2 desta)
-- SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE
--   FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'whatsapp%'
--  ORDER BY TABLE_NAME, CONSTRAINT_NAME;
--    -- 6 FKs (5 da V24 + 1 desta)
-- Se o FOREIGN KEY falhar com errno 150: SHOW ENGINE INNODB STATUS
-- (LATEST FOREIGN KEY ERROR).
