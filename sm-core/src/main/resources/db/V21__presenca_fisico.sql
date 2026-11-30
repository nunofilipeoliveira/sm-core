-- =====================================================================
-- SM-CORE | Presenças: estado de cada atleta em cada físico ligado
-- =====================================================================
-- Alvo: MariaDB 11.8. Melhoria presenca-fisico (.melhorias/presenca-fisico,
-- desenho §3). Depende da V11 (treino.id_treino_principal).
--
-- Objetivo:
--   Num treino com físico(s) ligado(s), registar por atleta o estado no
--   físico (Presente, Ausente (Avisou), Ausente (Não Avisou), Lesão) além
--   do estado na pista (presenca_jogador).
--
-- O que cria (InnoDB, utf8mb4_uca1400_ai_ci, como V7/V13):
--   presenca_fisico (filha de presencas e de treino, sem tenant_id: o
--   tenant vem de presencas.id_equipa -> escalao_epoca -> epoca)
--     - PK (id_presenca, id_treino, id_jogador)
--     - idx_presenca_fisico_treino (id_treino), idx_presenca_fisico_jogador (id_jogador)
--     - fk_presenca_fisico_presenca -> presencas(id) ON DELETE CASCADE
--     - fk_presenca_fisico_treino   -> treino(id)    ON DELETE CASCADE
--     - fk_presenca_fisico_jogador  -> jogador(id)
--     - chk_presenca_fisico_estado (os 4 estados)
--
-- Impacto nos dados existentes:
--   Nenhum. Só cria uma tabela vazia; sem INSERT, UPDATE nem DELETE.
--   Presenças antigas ficam "não registado" no físico. As tabelas
--   presencas, presenca_jogador e treino não são alteradas (metadata lock
--   curto no CREATE). Apagar uma presença ou um treino apaga as linhas
--   filhas; apagar um jogador com linhas falha (já falhava por
--   presenca_jogador).
--
-- Idempotência: CREATE TABLE IF NOT EXISTS (correr duas vezes não dá erro).
--
-- Ordem: DEPOIS da V11 e ANTES do backend novo (as leituras de presença
--   passam a ler esta tabela). Primeiro no schema de testes.
--
-- Reversão (só o dono; perde os estados do físico):
--   DROP TABLE presenca_fisico;
-- =====================================================================

SET NAMES utf8mb4;

-- 0) Pré-condição: V11 aplicada e PK int(11) nas tabelas alvo das FKs.
-- Se falhar: "Table '<schema>.ERRO_V21_requer_V11' doesn't exist" e o script pára.
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND ((TABLE_NAME = 'treino' AND COLUMN_NAME = 'id_treino_principal')
           OR (TABLE_NAME IN ('treino','jogador','presencas')
               AND COLUMN_NAME = 'id' AND COLUMN_TYPE = 'int(11)' AND COLUMN_KEY = 'PRI'))) = 4,
  'DO 0',
  'SELECT 1 FROM ERRO_V21_requer_V11');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 1) presenca_fisico
CREATE TABLE IF NOT EXISTS presenca_fisico (
  id_presenca INT(11)      NOT NULL COMMENT 'presencas.id (treino principal)',
  id_treino   INT(11)      NOT NULL COMMENT 'Físico ligado (treino.id com id_treino_principal)',
  id_jogador  INT(11)      NOT NULL COMMENT 'jogador.id',
  estado      VARCHAR(30)  NOT NULL,
  motivo      VARCHAR(100) NULL,
  PRIMARY KEY (id_presenca, id_treino, id_jogador),
  KEY idx_presenca_fisico_treino (id_treino),
  KEY idx_presenca_fisico_jogador (id_jogador),
  CONSTRAINT fk_presenca_fisico_presenca FOREIGN KEY (id_presenca) REFERENCES presencas (id) ON DELETE CASCADE,
  CONSTRAINT fk_presenca_fisico_treino FOREIGN KEY (id_treino) REFERENCES treino (id) ON DELETE CASCADE,
  CONSTRAINT fk_presenca_fisico_jogador FOREIGN KEY (id_jogador) REFERENCES jogador (id),
  CONSTRAINT chk_presenca_fisico_estado CHECK (estado IN ('Presente','Ausente (Avisou)','Ausente (Não Avisou)','Lesão'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- 2) Diagnóstico (opcional, só leitura)
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'presenca_fisico' ORDER BY ORDINAL_POSITION;  -- 5 colunas
-- SELECT CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'presenca_fisico';  -- jogador RESTRICT, presencas e treino CASCADE
-- Se o CREATE falhar com errno 150: SHOW ENGINE INNODB STATUS (LATEST FOREIGN KEY ERROR).
