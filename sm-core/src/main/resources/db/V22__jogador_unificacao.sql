-- =====================================================================
-- SM-CORE | Atletas: unificação de fichas duplicadas
-- =====================================================================
-- Alvo: MariaDB 11.8. Melhoria atletas-ativar-unificar
-- (.melhorias/atletas-ativar-unificar, desenho §3). Depende da V5
-- (utilizadores.id_jogador).
--
-- Objetivo:
--   Guardar cada unificação de duas fichas de atleta: a ficha que fica
--   (principal), a que sai (secundário, fica inativa), quem e quando, e um
--   JSON com tudo o que foi movido ou descartado (auditoria e reversão
--   manual). É também daqui que vem o texto "Unificado em X" da ficha.
--
-- O que cria (InnoDB, utf8mb4_uca1400_ai_ci, como V7/V21):
--   jogador_unificacao (filha de jogador, sem tenant_id: o tenant vem de
--   jogador.tenant_id, e os dois jogadores são sempre do mesmo tenant)
--     - PK (id)
--     - uq_jogador_unificacao_secundario (id_secundario): uma ficha só sai uma vez
--     - idx_jogador_unificacao_principal (id_principal)
--     - FKs para jogador (principal e secundário) e utilizadores (RESTRICT)
--     - chk_jogador_unificacao_par (principal <> secundário)
--     - chk_jogador_unificacao_detalhe (detalhe é JSON válido)
--
-- Impacto nos dados existentes:
--   Nenhum. Só cria uma tabela vazia; sem INSERT, UPDATE nem DELETE.
--   jogador e utilizadores não são alteradas (metadata lock curto no
--   CREATE). Apagar um jogador com unificações passa a falhar (já falhava
--   pelas outras FKs).
--
-- Idempotência: CREATE TABLE IF NOT EXISTS (correr duas vezes não dá erro).
--
-- Ordem: ANTES do backend novo. getJogadorbyID passa a fazer join a esta
--   tabela; sem ela falham a ficha do jogador e tudo o que a usa: getEquipa
--   (marcar presença, presença, performance, estatísticas), o histórico do
--   jogador, PerformanceWS, a edição da ficha pelo atleta e a página
--   Administração > Atletas. Primeiro no schema de testes.
--
-- Reversão (só o dono, depois de reverter o backend; perde a ligação
--   "unificado em" e a auditoria; os dados movidos NÃO voltam):
--   DROP TABLE jogador_unificacao;
-- =====================================================================

SET NAMES utf8mb4;

-- 0) Pré-condição: V5 aplicada e PK int(11) nas tabelas alvo das FKs.
-- Se falhar: "Table '<schema>.ERRO_V22_requer_V5' doesn't exist" e o script pára.
SET @sql = IF(
  (SELECT COUNT(*) FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND ((TABLE_NAME = 'utilizadores' AND COLUMN_NAME = 'id_jogador')
           OR (TABLE_NAME IN ('jogador','utilizadores')
               AND COLUMN_NAME = 'id' AND COLUMN_TYPE = 'int(11)' AND COLUMN_KEY = 'PRI'))) = 3,
  'DO 0',
  'SELECT 1 FROM ERRO_V22_requer_V5');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- 1) jogador_unificacao
CREATE TABLE IF NOT EXISTS jogador_unificacao (
  id            INT(11)  NOT NULL AUTO_INCREMENT,
  id_principal  INT(11)  NOT NULL COMMENT 'jogador.id (a ficha que fica)',
  id_secundario INT(11)  NOT NULL COMMENT 'jogador.id (a ficha que sai, fica inativa)',
  data          DATETIME NOT NULL,
  id_utilizador INT(11)  NOT NULL COMMENT 'utilizadores.id (ADMIN que unificou)',
  detalhe       LONGTEXT NOT NULL COMMENT 'JSON: fichas antes/depois, escolhas, linhas movidas e descartadas',
  PRIMARY KEY (id),
  UNIQUE KEY uq_jogador_unificacao_secundario (id_secundario),
  KEY idx_jogador_unificacao_principal (id_principal),
  CONSTRAINT fk_jogador_unificacao_principal FOREIGN KEY (id_principal) REFERENCES jogador (id),
  CONSTRAINT fk_jogador_unificacao_secundario FOREIGN KEY (id_secundario) REFERENCES jogador (id),
  CONSTRAINT fk_jogador_unificacao_utilizador FOREIGN KEY (id_utilizador) REFERENCES utilizadores (id),
  CONSTRAINT chk_jogador_unificacao_par CHECK (id_principal <> id_secundario),
  CONSTRAINT chk_jogador_unificacao_detalhe CHECK (json_valid(detalhe))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_uca1400_ai_ci;

-- 2) Diagnóstico (opcional, só leitura)
-- SELECT COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'jogador_unificacao' ORDER BY ORDINAL_POSITION;  -- 6 colunas
-- SELECT CONSTRAINT_NAME, REFERENCED_TABLE_NAME, DELETE_RULE FROM information_schema.REFERENTIAL_CONSTRAINTS
--  WHERE CONSTRAINT_SCHEMA = DATABASE() AND TABLE_NAME = 'jogador_unificacao';  -- 3 FKs RESTRICT
-- Inventário das referências a jogador (a unificação tem de tratar todas):
-- SELECT TABLE_NAME, COLUMN_NAME FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = DATABASE() AND COLUMN_NAME LIKE '%jogador%' ORDER BY 1, 2;
--  -- esperado: escalao_epoca_jogador, presenca_jogador, presenca_fisico, jogo_jogador,
--  -- jogo_evento (id_jogador, id_jogador_secundario), treino_convocado, treino_ausencia,
--  -- treino_confirmacao, treino_fisico_excluido, indisponibilidade, notificacao, staff,
--  -- utilizadores, utilizadores_ativar, jogador_historico, jogador_unificacao.
--  -- Qualquer outra tem de entrar em UnificacaoJogadorHelper antes do deploy.
-- Se o CREATE falhar com errno 150: SHOW ENGINE INNODB STATUS (LATEST FOREIGN KEY ERROR).
