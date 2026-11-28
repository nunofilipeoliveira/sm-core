-- =====================================================================
-- SM-CORE | Acesso de staff: ligação conta <-> elemento do staff
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS de MariaDB; não é MySQL).
-- Melhoria: acesso-staff (desenho .melhorias/acesso-staff/02-desenho.md,
-- secção 3, tarefas DBA-1 e DBA-2). Mesmo padrão da V5 (id_jogador).
-- Depende da V5 a V18 (o passo 0 pára o script se faltarem). V1-V18 não mudam.
--
-- Objetivo:
--   Permitir contas (perfil TREINADOR ou STAFF) criadas por convite e
--   ligadas a um único elemento do staff (staff.id).
--
-- O que cria:
--   utilizadores
--     - coluna  id_staff INT(11) NULL        (ficha de staff ligada à conta)
--     - índice  uq_utilizadores_id_staff     UNIQUE (uma conta por elemento;
--               vários NULL são permitidos)
--     - FK      fk_utilizadores_staff        id_staff -> staff(id), sem cascade
--   utilizadores_ativar
--     - coluna  id_staff INT(11) NULL        (ficha do convite de staff)
--     - índice  idx_utilizadores_ativar_id_staff (não único: o resetPWD
--               cria linhas pendentes repetidas para o mesmo user)
--     - FK      fk_utilizadores_ativar_staff id_staff -> staff(id), sem cascade
--   Coluna perfil (nas duas tabelas): sem alteração (varchar(100); 'STAFF'
--   cabe; sem CHECK). escalao_epoca_staff: sem alteração nem índices.
--
-- Verificações feitas no dump .claude/docs/schema-testes.sql (servidor
-- 11.8.6-MariaDB, dump de 2026-11-12; NÃO na BD viva):
--   - staff.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB, utf8mb3.
--   - utilizadores e utilizadores_ativar: InnoDB, utf8mb3, sem id_staff.
--   - O dump NÃO tem utilizadores.id_jogador (V5) nem as tabelas da V6 a
--     V18 (funcionalidade, treino, balneario...). Ver 03-dba.md (DBA-1) e
--     as QUERIES DE VERIFICAÇÃO abaixo.
--
-- QUERIES DE VERIFICAÇÃO (só leitura; correr à mão ANTES de aplicar):
-- SELECT @@version;
--    -- 11.8.x
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('utilizadores','utilizadores_ativar')
--    AND COLUMN_NAME IN ('id_jogador','id_staff');
--    -- esperado: 2 linhas id_jogador int(11) (V5) e 0 linhas id_staff
--    -- (se id_staff já existir com outra definição, o IF NOT EXISTS
--    -- ignorava-a em silêncio: parar e avisar)
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'balneario_restricao';
--    -- esperado: 1 linha (V18 aplicada)
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('staff','utilizadores','utilizadores_ativar');
--    -- 3 linhas, todas InnoDB
-- SELECT COLUMN_TYPE, COLUMN_KEY FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'staff' AND COLUMN_NAME = 'id';
--    -- int(11) PRI
-- SELECT COUNT(*) FROM utilizadores;  SELECT COUNT(*) FROM utilizadores_ativar;
--    -- anotar: têm de ser iguais depois de aplicar
--
-- Impacto nos dados existentes:
--   Nenhum. Só estrutura, sem INSERT/UPDATE/DELETE. As colunas novas ficam
--   NULL em todas as linhas, por isso o UNIQUE e as FKs não falham. Os
--   inserts atuais em utilizadores/utilizadores_ativar usam lista de
--   colunas e o backend atual ignora as colunas novas.
--   Efeito das FKs (só quando houver linhas com id_staff): uma ficha de
--   staff ligada a uma conta ou a um convite deixa de poder ser apagada
--   (RESTRICT). O backend não tem nenhum "DELETE FROM staff" (grep em
--   src/main/java): o staff é desativado (estado), não apagado.
--   Locks: ALTER em tabelas pequenas (utilizadores ~50 linhas no dump);
--   a FK toma um lock de metadados curto em staff.
--
-- Idempotência:
--   Colunas e índices com IF NOT EXISTS. As FKs só são criadas se não
--   existirem em information_schema.TABLE_CONSTRAINTS (SQL dinâmico), para
--   não depender de "FOREIGN KEY IF NOT EXISTS" com constraint nomeada.
--   Correr duas vezes não dá erro.
--   NÃO TESTADO: o agente não executa scripts. Correr duas vezes no schema
--   de testes (DBA-2b) fica para o dono.
--
-- Ordem de aplicação:
--   ANTES do backend acesso-staff (fase F0). O Dologin e o
--   carregaIdentidadeAtiva novos leem utilizadores.id_staff: um backend
--   novo sem a V19 parte o login de TODOS. Ordem em cada ambiente:
--   V19, backend, frontend. Primeiro no schema de testes, depois em
--   produção. Pode ir sozinha: o backend atual ignora as colunas.
--
-- Reversão (manual, só pelo dono, e só DEPOIS de reverter o backend e de
-- desativar as contas STAFF, ver desenho §8; normalmente não é
-- necessária, porque as colunas a NULL são ignoradas). Ordem: FK, índice,
-- coluna.
--   ALTER TABLE utilizadores DROP FOREIGN KEY fk_utilizadores_staff;
--   ALTER TABLE utilizadores DROP INDEX uq_utilizadores_id_staff;
--   ALTER TABLE utilizadores DROP COLUMN id_staff;
--   ALTER TABLE utilizadores_ativar DROP FOREIGN KEY fk_utilizadores_ativar_staff;
--   ALTER TABLE utilizadores_ativar DROP INDEX idx_utilizadores_ativar_id_staff;
--   ALTER TABLE utilizadores_ativar DROP COLUMN id_staff;
--
-- Nota de convenção: as FKs da base seguem <tabela>_<referencia>_FK; aqui
-- usam-se os nomes do desenho aprovado (fk_*/uq_*/idx_*), como na V5.
-- =====================================================================

SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: V5 (utilizadores.id_jogador) e V18 (balneario_restricao)
--    aplicadas NESTE schema
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V19_requer_V5_a_V18' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes de qualquer ALTER.
-- shortcut: tabela inexistente em vez de SIGNAL (SIGNAL fora de BEGIN...END
-- exige mudar o DELIMITER no cliente), como na V18.
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'utilizadores'
      AND COLUMN_NAME = 'id_jogador') = 1
  AND
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'balneario_restricao') = 1,
  'DO 0',
  'SELECT 1 FROM ERRO_V19_requer_V5_a_V18');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) utilizadores.id_staff
-- =====================================================================
ALTER TABLE utilizadores
  ADD COLUMN IF NOT EXISTS id_staff INT(11) NULL DEFAULT NULL COMMENT 'Ficha de staff ligada à conta (convite de staff)';

ALTER TABLE utilizadores
  ADD UNIQUE INDEX IF NOT EXISTS uq_utilizadores_id_staff (id_staff);

SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME = 'utilizadores'
      AND CONSTRAINT_NAME = 'fk_utilizadores_staff'
      AND CONSTRAINT_TYPE = 'FOREIGN KEY') = 0,
  'ALTER TABLE utilizadores ADD CONSTRAINT fk_utilizadores_staff FOREIGN KEY (id_staff) REFERENCES staff (id)',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 2) utilizadores_ativar.id_staff
-- =====================================================================
ALTER TABLE utilizadores_ativar
  ADD COLUMN IF NOT EXISTS id_staff INT(11) NULL DEFAULT NULL COMMENT 'Ficha de staff a ligar quando o convite é de staff';

ALTER TABLE utilizadores_ativar
  ADD INDEX IF NOT EXISTS idx_utilizadores_ativar_id_staff (id_staff);

SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE()
      AND TABLE_NAME = 'utilizadores_ativar'
      AND CONSTRAINT_NAME = 'fk_utilizadores_ativar_staff'
      AND CONSTRAINT_TYPE = 'FOREIGN KEY') = 0,
  'ALTER TABLE utilizadores_ativar ADD CONSTRAINT fk_utilizadores_ativar_staff FOREIGN KEY (id_staff) REFERENCES staff (id)',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 3) Diagnóstico (opcional, só leitura) - correr à mão depois de aplicar
-- =====================================================================
-- Estrutura criada:
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('utilizadores','utilizadores_ativar')
--    AND COLUMN_NAME = 'id_staff';
--    -- 2 linhas: int(11) YES NULL
-- SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE
--   FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME IN ('utilizadores','utilizadores_ativar')
--    AND COLUMN_NAME = 'id_staff';
--    -- uq_utilizadores_id_staff 0; idx_utilizadores_ativar_id_staff 1
-- SELECT TABLE_NAME, CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE
--   FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE()
--    AND CONSTRAINT_NAME IN ('fk_utilizadores_staff','fk_utilizadores_ativar_staff');
--    -- 2 linhas, REFERENCED_TABLE_NAME = staff, DELETE_RULE = RESTRICT
--
-- Q14: valores reais da função (tipo) no plantel, para confirmar que só
-- 'Treinador' e 'T-adjunto' (normalizados por CampoImportacao.funcao) dão
-- TREINADOR e ver valores fora da lista, NULL ou com espaços/maiúsculas:
-- SELECT CONCAT('[', tipo, ']') AS tipo, COUNT(*) AS n
--   FROM escalao_epoca_staff
--  GROUP BY tipo
--  ORDER BY n DESC;
--
-- Mesma pessoa repetida na mesma equipa (a tabela não tem PK):
-- SELECT id_escalao_epoca, id_staff, COUNT(*) AS n,
--        GROUP_CONCAT(tipo SEPARATOR ' | ') AS tipos
--   FROM escalao_epoca_staff
--  GROUP BY id_escalao_epoca, id_staff
-- HAVING COUNT(*) > 1;
--
-- Linhas órfãs no plantel (staff ou equipa inexistentes, ou NULL):
-- SELECT ees.*
--   FROM escalao_epoca_staff ees
--   LEFT JOIN staff s ON s.id = ees.id_staff
--   LEFT JOIN escalao_epoca ee ON ee.id = ees.id_escalao_epoca
--  WHERE s.id IS NULL OR ee.id IS NULL;
--
-- Staff ativo por tenant com equipa na época ativa (candidatos a convite):
-- SELECT s.tenant_id, COUNT(DISTINCT s.id) AS n
--   FROM staff s
--   JOIN escalao_epoca_staff ees ON ees.id_staff = s.id
--   JOIN escalao_epoca ee ON ee.id = ees.id_escalao_epoca
--   JOIN epoca e ON e.id = ee.id_epoca AND e.estado = '1' AND e.tenant_id = s.tenant_id
--  WHERE s.estado = 1
--  GROUP BY s.tenant_id;
--
-- Tenants com mais do que uma época ativa (o recálculo e a pertença do
-- STAFF assumem uma só):
-- SELECT tenant_id, COUNT(*) FROM epoca WHERE estado = '1'
--  GROUP BY tenant_id HAVING COUNT(*) > 1;
