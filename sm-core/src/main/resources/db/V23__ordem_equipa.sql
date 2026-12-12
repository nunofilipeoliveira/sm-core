-- =====================================================================
-- SM-CORE | Ordem das equipas da época (escalao_epoca)
-- =====================================================================
-- Alvo: MariaDB 11.8 (ADD COLUMN IF NOT EXISTS).
-- Melhoria: na Administração > Equipas da época, o admin sobe e desce as
-- equipas; essa ordem é usada nessa lista e na escolha da equipa no login.
--
-- O que cria:
--   escalao_epoca
--     - coluna ordem INT NULL (NULL = sem ordem definida)
--
-- Impacto nos dados existentes:
--   Só acrescenta a coluna; as equipas existentes ficam com ordem NULL e
--   continuam a aparecer pela ordem de criação (id), depois das que têm
--   ordem. Sem UPDATE/DELETE. Coluna no fim da tabela: instantânea em InnoDB.
--
-- Idempotência: ADD COLUMN IF NOT EXISTS; correr duas vezes não dá erro.
--
-- Ordem de aplicação:
--   ANTES do backend que lê a coluna (o login e a lista de equipas passam a
--   ordenar por ela e falham sem ela). Primeiro no schema de testes.
--
-- Reversão (manual, pelo dono):
--   ALTER TABLE escalao_epoca DROP COLUMN ordem;
-- =====================================================================

ALTER TABLE escalao_epoca
  ADD COLUMN IF NOT EXISTS ordem INT NULL DEFAULT NULL COMMENT 'Ordem da equipa nas listas (NULL = depois das ordenadas, por id)';

-- Diagnóstico (só leitura):
-- SELECT COUNT(*) AS total, COUNT(ordem) AS com_ordem FROM escalao_epoca;
