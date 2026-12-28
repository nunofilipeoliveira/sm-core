-- =====================================================================
-- SM-CORE | Login com impressão digital (passkeys / WebAuthn)
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS e INVISIBLE de MariaDB; não é
-- MySQL).
-- Melhoria: login-impressao-digital v1 (desenho
-- .melhorias/login-impressao-digital/02-desenho.md, secção 3, tarefa DBA-1).
-- Não depende de V1-V26 (só de utilizadores e logins, do schema base).
-- V1-V26 não mudam.
--
-- Objetivo:
--   - Guardar as passkeys de cada conta (credential id, chave pública,
--     contador, nome do aparelho, datas). Não há dados biométricos: a
--     impressão digital nunca sai do aparelho.
--   - Registar em logins o método de entrada (PALAVRA_PASSE / PASSKEY), Q6.
--
-- O que cria / altera:
--   utilizadores_passkey (NOVA; filha de utilizadores, SEM tenant_id, o
--     tenant vem do join a utilizadores.tenant_id; InnoDB,
--     utf8mb4_uca1400_ai_ci, como V24-V26)
--     - id               INT(11)         NOT NULL AUTO_INCREMENT, PK
--     - id_utilizador    INT(11)         NOT NULL
--     - id_credencial    VARBINARY(1023) NOT NULL (credential id em bruto)
--     - chave_publica    BLOB            NOT NULL (chave pública COSE)
--     - contador         BIGINT          NOT NULL DEFAULT 0
--     - nome_aparelho    VARCHAR(100)    NOT NULL
--     - data_criacao     DATETIME        NOT NULL
--     - data_ultimo_uso  DATETIME        NULL (NULL até à primeira entrada)
--     - uq_utilizadores_passkey_credencial (id_credencial)
--     - idx_utilizadores_passkey_utilizador (id_utilizador)
--     - fk_utilizadores_passkey_utilizador -> utilizadores(id) ON DELETE CASCADE
--     - chk_utilizadores_passkey_contador (contador >= 0)
--   logins (ALTERADA)
--     - coluna metodo VARCHAR(20) NOT NULL DEFAULT 'PALAVRA_PASSE' INVISIBLE,
--       no fim. Sem CHECK (o backend só escreve constantes; desenho 3.2).
--       Herda o charset da tabela (utf8mb3; valores só ASCII).
--   Total: 1 tabela nova (8 colunas, 1 único, 1 índice, 1 FK, 1 CHECK) e
--   1 coluna nova.
--
-- Porquê INVISIBLE (desenho X2): o backend atual faz
--   insert into logins values (?, now(), ?, ?)   (sem lista de colunas)
--   e select * from logins. Uma coluna visível partia o insert ("Column
--   count doesn't match") logo que a V27 fosse aplicada. Invisível, a
--   coluna não entra no insert posicional nem no select *: o backend atual
--   continua igual e o novo lê-a pelo nome.
--
-- Verificações (feitas no dump .claude/docs/schema-testes.sql; NÃO na BD
-- viva; o dump está desatualizado noutras tabelas, ex.: utilizadores sem
-- id_jogador/id_staff, por isso o passo 0 confirma o essencial na BD):
--   - Servidor do dump: 11.8.6-MariaDB.
--   - utilizadores.id: int(11) NOT NULL AUTO_INCREMENT, PK, InnoDB, utf8mb3
--     (o charset não conta numa FK de inteiros, como V24-V26).
--   - logins: id_utilizador int(11) NULL (FK logins_utilizadores_FK, RESTRICT),
--     data timestamp NULL, user varchar(100), tenant_name varchar(100);
--     InnoDB, utf8mb3_general_ci; sem PK; sem coluna metodo.
--   - Nomes novos (utilizadores_passkey, constraints, metodo): nenhum existe
--     em V1-V26.
--
-- QUERIES DE VERIFICAÇÃO (só leitura; correr à mão ANTES de aplicar e
-- guardar o resultado para comparar DEPOIS):
-- CHECKSUM TABLE utilizadores;
--    -- igual antes e depois (nenhuma conta é tocada)
-- SELECT COUNT(*) FROM logins;
--    -- igual antes e depois (salvo logins feitos entretanto)
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey';
--    -- esperado: 0 linhas (se houver, o IF NOT EXISTS ignorava-a em silêncio)
-- SELECT COLUMN_NAME FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'logins'
--  ORDER BY ORDINAL_POSITION;
--    -- esperado: id_utilizador, data, user, tenant_name (sem metodo)
-- SELECT @@version;   -- 11.8.x
--
-- Impacto nos dados existentes:
--   Sem INSERT/UPDATE/DELETE. Não toca nas linhas de utilizadores.
--   - utilizadores_passkey: nova e vazia. Backend atual: não a lê.
--   - logins: as linhas existentes passam a ler metodo = 'PALAVRA_PASSE'
--     (correto: todas foram com palavra-passe). O backend atual continua a
--     inserir sem a coluna e fica com o mesmo valor por omissão.
--   - FK com CASCADE: se o dono apagar uma conta à mão, as passkeys vão
--     junto. A FK RESTRICT de logins continua a impedir apagar contas com
--     logins (o backend não apaga contas).
--
-- Locks:
--   - CREATE TABLE: tabela nova e vazia; criar a FK toma um lock de
--     metadados curto em utilizadores (espera por transações abertas nela).
--   - ALTER TABLE logins: ADD COLUMN no fim com DEFAULT constante deve ser
--     INSTANT em InnoDB (NÃO VERIFICADO com INVISIBLE; se não for, copia a
--     tabela, que é pequena). Em qualquer caso toma um lock de metadados
--     exclusivo em logins: espera por transações abertas em logins e,
--     enquanto espera, os logins novos (insert into logins) ficam em fila.
--     Aplicar fora das horas de uso. Opcional, antes de aplicar:
--       SET SESSION lock_wait_timeout = 30;
--     (se expirar, o ALTER dá erro sem alterar nada; voltar a correr).
--
-- Idempotência:
--   - utilizadores_passkey: CREATE TABLE IF NOT EXISTS, com FK, único,
--     índice e CHECK dentro do CREATE (como V24/V26). Atenção: se a tabela
--     já existir com outra definição, é ignorada em silêncio (ver o SELECT
--     de estado e o diagnóstico no fim).
--   - logins.metodo: só se não existir em information_schema.COLUMNS (SQL
--     dinâmico, como V5/V19). Equivalente a ADD COLUMN IF NOT EXISTS, que
--     MariaDB 11.8 também suporta.
--   Correr duas vezes não dá erro.
--   NÃO TESTADO: o agente não executa scripts. A DBA-2 (correr duas vezes
--   no schema de testes) fica para o dono.
--
-- Ordem de aplicação:
--   Depois da V26. V27 -> backend da passkey -> (dono configura
--   sm.core.passkey.*) -> frontend. Primeiro no schema de testes, depois em
--   produção. Pode ir sozinha: é inerte para o backend atual (coluna
--   INVISIBLE, tabela não lida). O backend novo sem a V27 faz login com a
--   palavra-passe, mas o Histórico de Logins e as rotas de passkey dão 500:
--   NÃO configurar sm.core.passkey.* antes da V27.
--
-- Reversão (manual, só pelo dono, e só DEPOIS de desligar a configuração
-- sm.core.passkey.* ou de repor o backend anterior; os agentes nunca fazem
-- DROP):
--   DROP TABLE utilizadores_passkey;        -- perde todas as passkeys
--   ALTER TABLE logins DROP COLUMN metodo;  -- perde o método dos logins
--   (nenhuma outra tabela referencia utilizadores_passkey)
-- =====================================================================

SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: utilizadores InnoDB com id INT (para a FK) e logins
--    InnoDB NESTE schema
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V27_requer_utilizadores_logins_innodb' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes do CREATE e do ALTER.
-- shortcut: tabela inexistente em vez de SIGNAL, porque SIGNAL fora de um
-- bloco BEGIN...END exige mudar o DELIMITER no cliente (como a V24-V26).
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.TABLES t
     JOIN information_schema.COLUMNS c
       ON c.TABLE_SCHEMA = t.TABLE_SCHEMA AND c.TABLE_NAME = t.TABLE_NAME
    WHERE t.TABLE_SCHEMA = DATABASE()
      AND t.TABLE_NAME = 'utilizadores'
      AND t.ENGINE = 'InnoDB'
      AND c.COLUMN_NAME = 'id'
      AND c.DATA_TYPE = 'int') = 1
  AND
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'logins'
      AND ENGINE = 'InnoDB') = 1,
  'DO 0',
  'SELECT 1 FROM ERRO_V27_requer_utilizadores_logins_innodb');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) utilizadores_passkey
-- =====================================================================
CREATE TABLE IF NOT EXISTS utilizadores_passkey (
  id              INT(11)         NOT NULL AUTO_INCREMENT COMMENT 'Id interno (o único que sai para o cliente e para os logs)',
  id_utilizador   INT(11)         NOT NULL COMMENT 'utilizadores.id (o tenant vem pelo join)',
  id_credencial   VARBINARY(1023) NOT NULL COMMENT 'Credential ID WebAuthn em bruto (até 1023 bytes)',
  chave_publica   BLOB            NOT NULL COMMENT 'Chave pública COSE; nunca sai do servidor',
  contador        BIGINT          NOT NULL DEFAULT 0 COMMENT 'Contador de assinaturas do autenticador',
  nome_aparelho   VARCHAR(100)    NOT NULL COMMENT 'Gerado no servidor a partir do User-Agent',
  data_criacao    DATETIME        NOT NULL COMMENT 'Ativação (now() no backend)',
  data_ultimo_uso DATETIME        NULL DEFAULT NULL COMMENT 'Última entrada; NULL = nunca usada',
  PRIMARY KEY (id),
  UNIQUE KEY uq_utilizadores_passkey_credencial (id_credencial),
  KEY idx_utilizadores_passkey_utilizador (id_utilizador),
  CONSTRAINT fk_utilizadores_passkey_utilizador FOREIGN KEY (id_utilizador) REFERENCES utilizadores (id) ON DELETE CASCADE,
  CONSTRAINT chk_utilizadores_passkey_contador CHECK (contador >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 2) logins.metodo (INVISIBLE: o insert posicional e o select * atuais
--    não a veem)
-- =====================================================================
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'logins'
      AND COLUMN_NAME = 'metodo') = 0,
  'ALTER TABLE logins ADD COLUMN metodo VARCHAR(20) NOT NULL DEFAULT ''PALAVRA_PASSE'' INVISIBLE COMMENT ''PALAVRA_PASSE / PASSKEY''',
  'DO 0');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 3) Estado (só leitura): esperado tabela = 1, colunas = 8,
--    fk_cascade = 1, unico = 1, indice = 1, check_contador = 1,
--    linhas = 0, metodo_invisivel = 1, logins_nao_palavra_passe = 0
--    (linhas e logins_nao_palavra_passe = 0 logo a seguir a aplicar,
--    antes do backend novo).
-- =====================================================================
SELECT
  (SELECT COUNT(*) FROM information_schema.TABLES
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey'
      AND ENGINE = 'InnoDB') AS tabela,
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey') AS colunas,
  (SELECT COUNT(*) FROM information_schema.REFERENTIAL_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey'
      AND CONSTRAINT_NAME = 'fk_utilizadores_passkey_utilizador'
      AND REFERENCED_TABLE_NAME = 'utilizadores'
      AND DELETE_RULE = 'CASCADE') AS fk_cascade,
  (SELECT COUNT(*) FROM information_schema.TABLE_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey'
      AND CONSTRAINT_NAME = 'uq_utilizadores_passkey_credencial'
      AND CONSTRAINT_TYPE = 'UNIQUE') AS unico,
  (SELECT COUNT(DISTINCT INDEX_NAME) FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey'
      AND INDEX_NAME = 'idx_utilizadores_passkey_utilizador') AS indice,
  (SELECT COUNT(*) FROM information_schema.CHECK_CONSTRAINTS
    WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey'
      AND CONSTRAINT_NAME = 'chk_utilizadores_passkey_contador') AS check_contador,
  (SELECT COUNT(*) FROM utilizadores_passkey) AS linhas,
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'logins'
      AND COLUMN_NAME = 'metodo'
      AND COLUMN_TYPE = 'varchar(20)'
      AND IS_NULLABLE = 'NO'
      AND COLUMN_DEFAULT IN ('''PALAVRA_PASSE''', 'PALAVRA_PASSE')
      AND EXTRA LIKE '%INVISIBLE%') AS metodo_invisivel,
  (SELECT COUNT(*) FROM logins WHERE metodo <> 'PALAVRA_PASSE') AS logins_nao_palavra_passe;

-- =====================================================================
-- 4) Diagnóstico (opcional) - correr à mão depois de aplicar
-- =====================================================================
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey';
--    -- 1 linha, InnoDB, utf8mb4_uca1400_ai_ci
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT, EXTRA
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME IN ('utilizadores_passkey','logins')
--  ORDER BY TABLE_NAME, ORDINAL_POSITION;
--    -- logins: 5 colunas, metodo varchar(20) NO 'PALAVRA_PASSE' INVISIBLE (a última)
--    -- utilizadores_passkey: 8 colunas; só data_ultimo_uso YES; id auto_increment
-- SELECT INDEX_NAME, NON_UNIQUE, COLUMN_NAME FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'utilizadores_passkey'
--  ORDER BY INDEX_NAME, SEQ_IN_INDEX;
--    -- PRIMARY (id); uq_utilizadores_passkey_credencial NON_UNIQUE = 0;
--    -- idx_utilizadores_passkey_utilizador
-- SELECT * FROM logins ORDER BY data DESC LIMIT 1;
--    -- 4 colunas (metodo não aparece no select *)
-- SELECT id_utilizador, data, user, tenant_name, metodo FROM logins ORDER BY data DESC LIMIT 1;
--    -- 5 colunas, metodo = PALAVRA_PASSE
-- CHECKSUM TABLE utilizadores;
-- SELECT COUNT(*) FROM logins;
--    -- iguais aos valores guardados antes de aplicar
--
-- Teste de compatibilidade do insert posicional do backend atual (ESCREVE,
-- mas é desfeito; só no schema de testes, numa sessão com autocommit; o
-- dono decide se corre):
-- START TRANSACTION;
-- INSERT INTO logins VALUES ((SELECT MIN(id) FROM utilizadores), now(), 'teste_v27', 'teste_v27');
--    -- esperado: 1 linha, sem "Column count doesn't match"
-- SELECT metodo FROM logins WHERE user = 'teste_v27';
--    -- esperado: PALAVRA_PASSE
-- ROLLBACK;
-- SELECT COUNT(*) FROM logins WHERE user = 'teste_v27';
--    -- esperado: 0
--
-- Se o FOREIGN KEY falhar com errno 150: SHOW ENGINE INNODB STATUS
-- (LATEST FOREIGN KEY ERROR).
