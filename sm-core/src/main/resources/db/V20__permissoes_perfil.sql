-- =====================================================================
-- SM-CORE | Permissões configuráveis por perfil (por clube)
-- =====================================================================
-- Alvo: MariaDB 11.8 (sintaxe IF NOT EXISTS de MariaDB; não é MySQL).
-- Melhoria: gestao-perfis (desenho .melhorias/gestao-perfis/02-desenho.md,
-- secção 3, tarefas DBA-1 e DBA-2; especificação R5-R8). Padrão da V6.
-- Depende da V19 (o passo 0 pára o script se faltar). V1-V19 não mudam.
--
-- Objetivo:
--   Catálogo de 6 permissões (fichas, performance, presenças, jogos), o
--   valor por omissão de cada uma para os perfis configuráveis
--   (TREINADOR, UTILIZADOR, STAFF), o valor que o ADMIN de cada clube
--   escolher e o histórico das alterações. O ADMIN e o ATLETA não são
--   configuráveis (CHECK de perfil).
--
-- O que cria:
--   permissao                         (catálogo)
--     - uq_permissao_codigo           UNIQUE (codigo)
--     - 6 linhas (INSERT IGNORE): VER_FICHAS, EDITAR_FICHAS,
--       VER_PERFORMANCE, GERIR_PRESENCAS, VER_JOGOS, EDITAR_JOGOS
--   permissao_omissao                 (valor por omissão por perfil)
--     - PK (id_permissao, perfil)
--     - fk_permissao_omissao_permissao -> permissao(id)
--     - chk_permissao_omissao_perfil / chk_permissao_omissao_estado
--     - 18 linhas (INSERT IGNORE): a tabela R5 da especificação
--   permissao_tenant                  (valor por clube e perfil; tabela
--                                      raiz, por isso tem tenant_id)
--     - uq_permissao_tenant           UNIQUE (tenant_id, perfil, id_permissao)
--     - fk_permissao_tenant_permissao  -> permissao(id)
--     - fk_permissao_tenant_utilizador -> utilizadores(id)
--     - chk_permissao_tenant_perfil / chk_permissao_tenant_estado
--     - sem linhas: sem registo do clube vale permissao_omissao
--   permissao_tenant_historico        (auditoria, R8)
--     - idx_permissao_tenant_historico (tenant_id, perfil, data)
--     - fk_permissao_tenant_historico_permissao  -> permissao(id)
--     - fk_permissao_tenant_historico_utilizador -> utilizadores(id)
--     - CHECKs de perfil, estado_anterior, estado e motivo
--   Todas as FKs sem cascade. INT(11) com sinal, como utilizadores.id
--   (int(11) no dump). utf8mb4 / utf8mb4_uca1400_ai_ci, como a V6 e
--   performance_config. utilizadores é utf8mb3, mas a FK é entre
--   inteiros, por isso o charset não conta (como na V6).
--
-- Impacto nos dados existentes:
--   Nenhum. Só cria tabelas novas; não altera tabelas nem dados
--   existentes. As únicas linhas inseridas são o catálogo (6) e a
--   omissão (18), em tabelas novas. permissao_tenant fica vazia, por
--   isso todos os clubes ficam com a R5, que é o comportamento de hoje.
--   O backend atual não usa estas tabelas.
--
-- Idempotência:
--   CREATE TABLE IF NOT EXISTS, com índices, FKs e CHECKs dentro do
--   CREATE. Os seeds com INSERT IGNORE, protegidos pelo UNIQUE de codigo
--   e pela PK (id_permissao, perfil). Correr duas vezes não dá erro nem
--   duplica.
--   Atenção: se uma tabela já existir com outra definição, o IF NOT
--   EXISTS ignora-a em silêncio; e o INSERT IGNORE não corrige uma linha
--   que já exista com outro estado. A consulta comparativa do passo 6
--   deteta as duas situações (tem de dar 0 linhas).
--   NÃO TESTADO: o agente não executa scripts. Correr duas vezes no
--   schema de testes fica para o dono (DBA-3).
--
-- Ordem de aplicação (em cada ambiente; primeiro testes, depois produção):
--   V19 -> V20 -> backend (acesso-staff + gestao-perfis) -> frontend.
--   ANTES do backend: um backend novo sem a V20 recusa as 6 áreas a
--   TREINADOR, UTILIZADOR e STAFF (erro de leitura = recusa). Pode ir
--   sozinha: o backend atual ignora as tabelas.
--
-- Reversão (manual, só pelo dono, e só DEPOIS de reverter o backend,
-- desenho §8; normalmente não é necessária). Ordem: filhas primeiro.
--   DROP TABLE permissao_tenant_historico;
--   DROP TABLE permissao_tenant;
--   DROP TABLE permissao_omissao;
--   DROP TABLE permissao;
--
-- Reposição de emergência sem reverter nada (manual, pelo dono): volta o
-- clube <n> aos valores por omissão; o histórico fica.
--   DELETE FROM permissao_tenant WHERE tenant_id = <n>;
-- =====================================================================

-- Os nomes e descrições têm acentos: garante que a sessão envia UTF-8.
SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: V19 (utilizadores.id_staff) aplicada NESTE schema
-- =====================================================================
-- Se falhar, o PREPARE dá o erro
--   "Table '<schema>.ERRO_V20_requer_V19' doesn't exist"
-- e o script pára aqui (no cliente mysql; no DBeaver, se o tratamento de
-- erros do script estiver em "parar"), antes de qualquer CREATE.
-- shortcut: tabela inexistente em vez de SIGNAL (SIGNAL fora de BEGIN...END
-- exige mudar o DELIMITER no cliente), como na V18 e na V19.
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'utilizadores'
      AND COLUMN_NAME = 'id_staff') = 1,
  'DO 0',
  'SELECT 1 FROM ERRO_V20_requer_V19');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) permissao (catálogo)
-- =====================================================================
CREATE TABLE IF NOT EXISTS permissao (
  id        INT(11)      NOT NULL AUTO_INCREMENT,
  codigo    VARCHAR(50)  NOT NULL COMMENT 'Identificador estável usado pelo código (ex.: VER_FICHAS)',
  nome      VARCHAR(100) NOT NULL COMMENT 'Nome mostrado na grelha Perfis e permissões',
  descricao VARCHAR(255) NULL DEFAULT NULL COMMENT 'Descrição mostrada na grelha Perfis e permissões',
  ordem     INT(11)      NOT NULL DEFAULT 0 COMMENT 'Ordem das colunas na grelha',
  PRIMARY KEY (id),
  UNIQUE KEY uq_permissao_codigo (codigo)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

INSERT IGNORE INTO permissao (codigo, nome, descricao, ordem) VALUES
  ('VER_FICHAS',      'Ver fichas',
   'Abrir as fichas de atletas e de staff (contactos, documentos, faltas e histórico).', 1),
  ('EDITAR_FICHAS',   'Editar fichas',
   'Criar e editar fichas de atletas e de staff, incluindo fotos e licenças. Exige "Ver fichas".', 2),
  ('VER_PERFORMANCE', 'Ver performance',
   'Consultar e registar a performance dos atletas, se a equipa a tiver ligada.', 3),
  ('GERIR_PRESENCAS', 'Registar e gerir presenças',
   'Marcar, consultar e editar presenças de treinos. Eliminar continua só para o administrador.', 4),
  ('VER_JOGOS',       'Ver jogos',
   'Lista de jogos, detalhe, convocatória e estatísticas.', 5),
  ('EDITAR_JOGOS',    'Editar jogos',
   'Criar, editar e apagar jogos, convocatória e registo ao vivo. Exige "Ver jogos".', 6);

-- =====================================================================
-- 2) permissao_omissao (valor por omissão por perfil)
-- =====================================================================
CREATE TABLE IF NOT EXISTS permissao_omissao (
  id_permissao INT(11)     NOT NULL,
  perfil       VARCHAR(20) NOT NULL COMMENT 'TREINADOR, UTILIZADOR ou STAFF',
  estado       VARCHAR(1)  NOT NULL COMMENT '1 = permitido / 0 = recusado quando o clube não tem configuração',
  PRIMARY KEY (id_permissao, perfil),
  CONSTRAINT fk_permissao_omissao_permissao FOREIGN KEY (id_permissao) REFERENCES permissao (id),
  CONSTRAINT chk_permissao_omissao_perfil CHECK (perfil IN ('TREINADOR','UTILIZADOR','STAFF')),
  CONSTRAINT chk_permissao_omissao_estado CHECK (estado IN ('0','1'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- Tabela R5 da especificação (18 linhas).
INSERT IGNORE INTO permissao_omissao (id_permissao, perfil, estado)
SELECT p.id, x.perfil, x.estado
  FROM (
          SELECT 'VER_FICHAS'      AS codigo, 'TREINADOR'  AS perfil, '1' AS estado
UNION ALL SELECT 'VER_FICHAS',      'UTILIZADOR', '1'
UNION ALL SELECT 'VER_FICHAS',      'STAFF',      '0'
UNION ALL SELECT 'EDITAR_FICHAS',   'TREINADOR',  '1'
UNION ALL SELECT 'EDITAR_FICHAS',   'UTILIZADOR', '1'
UNION ALL SELECT 'EDITAR_FICHAS',   'STAFF',      '0'
UNION ALL SELECT 'VER_PERFORMANCE', 'TREINADOR',  '1'
UNION ALL SELECT 'VER_PERFORMANCE', 'UTILIZADOR', '0'
UNION ALL SELECT 'VER_PERFORMANCE', 'STAFF',      '0'
UNION ALL SELECT 'GERIR_PRESENCAS', 'TREINADOR',  '1'
UNION ALL SELECT 'GERIR_PRESENCAS', 'UTILIZADOR', '1'
UNION ALL SELECT 'GERIR_PRESENCAS', 'STAFF',      '1'
UNION ALL SELECT 'VER_JOGOS',       'TREINADOR',  '1'
UNION ALL SELECT 'VER_JOGOS',       'UTILIZADOR', '1'
UNION ALL SELECT 'VER_JOGOS',       'STAFF',      '1'
UNION ALL SELECT 'EDITAR_JOGOS',    'TREINADOR',  '1'
UNION ALL SELECT 'EDITAR_JOGOS',    'UTILIZADOR', '1'
UNION ALL SELECT 'EDITAR_JOGOS',    'STAFF',      '1'
       ) x
  JOIN permissao p ON p.codigo = x.codigo;

-- =====================================================================
-- 3) permissao_tenant (valor escolhido pelo ADMIN de cada clube)
-- =====================================================================
CREATE TABLE IF NOT EXISTS permissao_tenant (
  id                      INT(11)     NOT NULL AUTO_INCREMENT,
  id_permissao            INT(11)     NOT NULL,
  tenant_id               INT(11)     NOT NULL,
  perfil                  VARCHAR(20) NOT NULL COMMENT 'TREINADOR, UTILIZADOR ou STAFF',
  estado                  VARCHAR(1)  NOT NULL COMMENT '1 = permitido / 0 = recusado',
  data_alteracao          DATETIME    NOT NULL COMMENT 'Última mudança de estado',
  id_utilizador_alteracao INT(11)     NOT NULL COMMENT 'Quem fez a última mudança (utilizadores.id)',
  PRIMARY KEY (id),
  UNIQUE KEY uq_permissao_tenant (tenant_id, perfil, id_permissao),
  CONSTRAINT fk_permissao_tenant_permissao FOREIGN KEY (id_permissao) REFERENCES permissao (id),
  CONSTRAINT fk_permissao_tenant_utilizador FOREIGN KEY (id_utilizador_alteracao) REFERENCES utilizadores (id),
  CONSTRAINT chk_permissao_tenant_perfil CHECK (perfil IN ('TREINADOR','UTILIZADOR','STAFF')),
  CONSTRAINT chk_permissao_tenant_estado CHECK (estado IN ('0','1'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 4) permissao_tenant_historico (auditoria, R8; o backend nunca apaga)
-- =====================================================================
CREATE TABLE IF NOT EXISTS permissao_tenant_historico (
  id              INT(11)     NOT NULL AUTO_INCREMENT,
  id_permissao    INT(11)     NOT NULL,
  tenant_id       INT(11)     NOT NULL,
  perfil          VARCHAR(20) NOT NULL COMMENT 'TREINADOR, UTILIZADOR ou STAFF',
  estado_anterior VARCHAR(1)  NOT NULL COMMENT 'Valor efetivo antes da mudança: 1 / 0',
  estado          VARCHAR(1)  NOT NULL COMMENT 'Valor novo: 1 / 0',
  motivo          VARCHAR(20) NOT NULL DEFAULT 'ALTERACAO' COMMENT 'ALTERACAO (gravar) ou REPOR (valores por omissão)',
  data            DATETIME    NOT NULL,
  id_utilizador   INT(11)     NOT NULL COMMENT 'Quem mudou (utilizadores.id)',
  PRIMARY KEY (id),
  KEY idx_permissao_tenant_historico (tenant_id, perfil, data),
  CONSTRAINT fk_permissao_tenant_historico_permissao FOREIGN KEY (id_permissao) REFERENCES permissao (id),
  CONSTRAINT fk_permissao_tenant_historico_utilizador FOREIGN KEY (id_utilizador) REFERENCES utilizadores (id),
  CONSTRAINT chk_permissao_tenant_historico_perfil CHECK (perfil IN ('TREINADOR','UTILIZADOR','STAFF')),
  CONSTRAINT chk_permissao_tenant_historico_estado_anterior CHECK (estado_anterior IN ('0','1')),
  CONSTRAINT chk_permissao_tenant_historico_estado CHECK (estado IN ('0','1')),
  CONSTRAINT chk_permissao_tenant_historico_motivo CHECK (motivo IN ('ALTERACAO','REPOR'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- =====================================================================
-- 5) Diagnóstico de leitura ANTES de aplicar (só leitura; correr à mão)
-- =====================================================================
-- SELECT @@version;
--    -- 11.8.x
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE()
--    AND TABLE_NAME = 'utilizadores' AND COLUMN_NAME IN ('id','id_jogador','id_staff');
--    -- 3 linhas: id int(11), id_jogador int(11) (V5), id_staff int(11) (V19)
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'permissao%';
--    -- 0 linhas antes da 1.ª execução (se houver, parar e avisar:
--    -- o IF NOT EXISTS ignorava-as em silêncio)
-- Perfis existentes (Q13; os parênteses retos mostram espaços). Valores
-- fora de ADMIN, TREINADOR, UTILIZADOR, ATLETA, STAFF e NULL são tratados
-- como UTILIZADOR pelo backend. Correr em testes e em produção:
-- SELECT CONCAT('[', perfil, ']') AS perfil, COUNT(*) AS n
--   FROM utilizadores
--  GROUP BY perfil
--  ORDER BY n DESC;
-- O mesmo por clube:
-- SELECT tenant_id, CONCAT('[', perfil, ']') AS perfil, COUNT(*) AS n
--   FROM utilizadores
--  GROUP BY tenant_id, perfil
--  ORDER BY tenant_id, n DESC;

-- =====================================================================
-- 6) Diagnóstico DEPOIS de aplicar (só leitura; correr à mão)
-- =====================================================================
-- Comparação com a tabela R5: TEM DE DAR 0 LINHAS.
-- SELECT x.codigo, x.perfil, x.esperado, po.estado
--   FROM (
--           SELECT 'VER_FICHAS' AS codigo, 'TREINADOR' AS perfil, '1' AS esperado
-- UNION ALL SELECT 'VER_FICHAS',      'UTILIZADOR', '1'
-- UNION ALL SELECT 'VER_FICHAS',      'STAFF',      '0'
-- UNION ALL SELECT 'EDITAR_FICHAS',   'TREINADOR',  '1'
-- UNION ALL SELECT 'EDITAR_FICHAS',   'UTILIZADOR', '1'
-- UNION ALL SELECT 'EDITAR_FICHAS',   'STAFF',      '0'
-- UNION ALL SELECT 'VER_PERFORMANCE', 'TREINADOR',  '1'
-- UNION ALL SELECT 'VER_PERFORMANCE', 'UTILIZADOR', '0'
-- UNION ALL SELECT 'VER_PERFORMANCE', 'STAFF',      '0'
-- UNION ALL SELECT 'GERIR_PRESENCAS', 'TREINADOR',  '1'
-- UNION ALL SELECT 'GERIR_PRESENCAS', 'UTILIZADOR', '1'
-- UNION ALL SELECT 'GERIR_PRESENCAS', 'STAFF',      '1'
-- UNION ALL SELECT 'VER_JOGOS',       'TREINADOR',  '1'
-- UNION ALL SELECT 'VER_JOGOS',       'UTILIZADOR', '1'
-- UNION ALL SELECT 'VER_JOGOS',       'STAFF',      '1'
-- UNION ALL SELECT 'EDITAR_JOGOS',    'TREINADOR',  '1'
-- UNION ALL SELECT 'EDITAR_JOGOS',    'UTILIZADOR', '1'
-- UNION ALL SELECT 'EDITAR_JOGOS',    'STAFF',      '1'
--        ) x
--   LEFT JOIN permissao p ON p.codigo = x.codigo
--   LEFT JOIN permissao_omissao po ON po.id_permissao = p.id AND po.perfil = x.perfil
--  WHERE po.estado IS NULL OR po.estado <> x.esperado;
--
-- Linhas a mais na omissão (fora da R5): TEM DE DAR 0 LINHAS.
-- SELECT p.codigo, po.perfil, po.estado
--   FROM permissao_omissao po JOIN permissao p ON p.id = po.id_permissao
--  WHERE p.codigo NOT IN ('VER_FICHAS','EDITAR_FICHAS','VER_PERFORMANCE',
--                         'GERIR_PRESENCAS','VER_JOGOS','EDITAR_JOGOS');
--
-- SELECT codigo, nome, ordem FROM permissao ORDER BY ordem;  -- 6 linhas, 1 a 6
-- SELECT COUNT(*) FROM permissao_omissao;                    -- 18
-- SELECT COUNT(*) FROM permissao_tenant;                     -- 0
-- SELECT COUNT(*) FROM permissao_tenant_historico;           -- 0
--
-- Estrutura (como na V6):
-- SELECT TABLE_NAME, ENGINE, TABLE_COLLATION
--   FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'permissao%';
--    -- 4 linhas, InnoDB, utf8mb4_uca1400_ai_ci
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE, COLUMN_DEFAULT
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'permissao%'
--  ORDER BY TABLE_NAME, ORDINAL_POSITION;
-- SELECT TABLE_NAME, INDEX_NAME, NON_UNIQUE, SEQ_IN_INDEX, COLUMN_NAME
--   FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'permissao%'
--  ORDER BY TABLE_NAME, INDEX_NAME, SEQ_IN_INDEX;
-- SELECT TABLE_NAME, CONSTRAINT_NAME, CONSTRAINT_TYPE
--   FROM information_schema.TABLE_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'permissao%'
--  ORDER BY TABLE_NAME, CONSTRAINT_TYPE, CONSTRAINT_NAME;
--    -- 4 PRIMARY KEY, 2 UNIQUE, 5 FOREIGN KEY, 8 CHECK
-- SELECT CONSTRAINT_NAME, TABLE_NAME, REFERENCED_TABLE_NAME, DELETE_RULE
--   FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME LIKE 'permissao%';
--    -- 5 linhas, DELETE_RULE = RESTRICT
