-- =====================================================================
-- SM-CORE | Funcionalidade LOGIN_PASSKEY (entrada com impressão digital
--           ligada por clube, só pelo super-utilizador)
-- =====================================================================
-- Alvo: MariaDB 11.8.
-- Melhoria: login-impressao-digital v1.1 (desenho
-- .melhorias/login-impressao-digital/02-desenho.md, secções V.2, V.3 e
-- V.5, tarefa DBA-v1.1). Depende da V6 (tabela funcionalidade).
-- NÃO depende da V27.
--
-- Objetivo:
--   Acrescentar ao catálogo de funcionalidades a linha LOGIN_PASSKEY, para
--   que a entrada com impressão digital passe a ser ligada ou desligada
--   por clube. A regra "só o super-utilizador altera" está no código
--   (FuncionalidadeHelper.SO_SUPER_UTILIZADOR), não na BD.
--
-- O que cria:
--   1 linha em funcionalidade (INSERT IGNORE):
--     codigo         'LOGIN_PASSKEY'
--     nome           'Entrada com impressão digital'
--     descricao      'Entrar na aplicação com a impressão digital, o rosto
--                     ou o PIN do telemóvel. Só o super-utilizador pode
--                     ligar ou desligar.'
--     estado_omissao '0' (desligado nos 5 clubes)
--   Sem tabelas, colunas nem índices novos. Sem linhas em
--   funcionalidade_tenant: sem registo vale estado_omissao, ou seja,
--   desligado em todos os clubes (id_utilizador_alteracao é NOT NULL com
--   FK e não há conta "do sistema" para pré-ligar algum clube).
--
-- Impacto nos dados existentes:
--   Nenhuma linha existente é alterada. Só 1 linha nova numa tabela de
--   catálogo. Efeito imediato com o backend v1.1: as passkeys ficam
--   DESLIGADAS em todos os clubes até o super-utilizador as ligar. Se já
--   houver passkeys ativadas (V27), deixam de entrar até lá (ficam
--   guardadas; quem as tem entra com a palavra-passe). Contar antes com o
--   diagnóstico "antes de aplicar" no fim.
--
-- Idempotência:
--   INSERT IGNORE protegido pelo UNIQUE uq_funcionalidade_codigo (V6).
--   O passo 0 confirma que esse UNIQUE existe, senão a 2.a execução
--   duplicaria a linha. Correr duas vezes não dá erro nem duplica.
--   Se a linha já existir com outro nome/descrição, o INSERT IGNORE não a
--   corrige (ver o SELECT do passo 2).
--
-- Ordem de aplicação (desenho V.5): backend v1.1 -> V28 -> frontend v1.1.
--   A V28 vai DEPOIS do backend v1.1: com o backend anterior, qualquer
--   ADMIN veria a linha e poderia ligá-la (o backend anterior não conhece
--   a regra do super-utilizador). Se for preciso aplicá-la antes,
--   confirmar depois, com o diagnóstico, que nenhum ADMIN a ligou.
--   Backend v1.1 sem a V28 é seguro (passkeys desligadas em todos os
--   clubes). Primeiro no schema de testes, depois em produção.
--
-- Reversão (manual, só pelo dono; os agentes não fazem DELETE):
--   A linha pode ficar: o backend anterior ignora-a (só a mostra na
--   página Funcionalidades). Para a retirar, só se não houver linhas com
--   esse id em funcionalidade_tenant nem em funcionalidade_tenant_historico
--   (FKs sem cascade):
--   -- SELECT id FROM funcionalidade WHERE codigo = 'LOGIN_PASSKEY';
--   -- SELECT COUNT(*) FROM funcionalidade_tenant WHERE id_funcionalidade = <id>;
--   -- SELECT COUNT(*) FROM funcionalidade_tenant_historico WHERE id_funcionalidade = <id>;
--   -- DELETE FROM funcionalidade WHERE codigo = 'LOGIN_PASSKEY';  -- só com ambos a 0
-- =====================================================================

-- A descrição tem acentos: garante que a sessão envia UTF-8.
SET NAMES utf8mb4;

-- =====================================================================
-- 0) Pré-condição: V6 aplicada NESTE schema
-- =====================================================================
-- Exige funcionalidade com as 4 colunas usadas e o UNIQUE de codigo (sem
-- ele o INSERT IGNORE não seria idempotente). Se falhar, o PREPARE dá o
-- erro "Table '<schema>.ERRO_V28_requer_V6_funcionalidade_aplicada'
-- doesn't exist" e o script pára aqui (no cliente mysql; no DBeaver, se o
-- tratamento de erros do script estiver em "parar"), antes do INSERT.
-- shortcut: tabela inexistente em vez de SIGNAL, porque SIGNAL fora de um
-- bloco BEGIN...END exige mudar o DELIMITER no cliente (como a V7).
SET @sql = IF(
  (SELECT COUNT(*)
     FROM information_schema.COLUMNS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'funcionalidade'
      AND COLUMN_NAME IN ('codigo','nome','descricao','estado_omissao')) = 4
  AND
  (SELECT COUNT(*)
     FROM information_schema.STATISTICS
    WHERE TABLE_SCHEMA = DATABASE()
      AND TABLE_NAME = 'funcionalidade'
      AND INDEX_NAME = 'uq_funcionalidade_codigo'
      AND NON_UNIQUE = 0
      AND COLUMN_NAME = 'codigo') = 1,
  'DO 0',
  'SELECT 1 FROM ERRO_V28_requer_V6_funcionalidade_aplicada');
PREPARE stmt FROM @sql;
EXECUTE stmt;
DEALLOCATE PREPARE stmt;

-- =====================================================================
-- 1) Linha do catálogo
-- =====================================================================
INSERT IGNORE INTO funcionalidade (codigo, nome, descricao, estado_omissao)
VALUES ('LOGIN_PASSKEY', 'Entrada com impressão digital',
        'Entrar na aplicação com a impressão digital, o rosto ou o PIN do telemóvel. Só o super-utilizador pode ligar ou desligar.',
        '0');

-- =====================================================================
-- 2) Estado (só leitura)
-- =====================================================================
-- Esperado: 1 linha
--   LOGIN_PASSKEY | Entrada com impressão digital | Entrar na aplicação
--   com a impressão digital, o rosto ou o PIN do telemóvel. Só o
--   super-utilizador pode ligar ou desligar. | 0 | 0
-- (o último 0 = nenhum clube com registo em funcionalidade_tenant)
SELECT f.codigo, f.nome, f.descricao, f.estado_omissao,
       (SELECT COUNT(*) FROM funcionalidade_tenant ft
         WHERE ft.id_funcionalidade = f.id) AS clubes_com_registo
  FROM funcionalidade f
 WHERE f.codigo = 'LOGIN_PASSKEY';

-- =====================================================================
-- 3) Diagnóstico (opcional, só leitura) - correr à mão
-- =====================================================================
-- Antes de aplicar (se a V27 já estiver aplicada): passkeys por clube,
-- que deixam de entrar até o super-utilizador ligar a funcionalidade.
-- SELECT u.tenant_id, COUNT(*)
--   FROM utilizadores_passkey p JOIN utilizadores u ON u.id = p.id_utilizador
--  GROUP BY u.tenant_id;
--
-- Depois de aplicar:
-- SELECT * FROM funcionalidade WHERE codigo = 'LOGIN_PASSKEY';
--    -- 1 linha, estado_omissao '0'
-- SELECT COUNT(*) FROM funcionalidade WHERE codigo = 'LOGIN_PASSKEY';
--    -- 1 (também depois da 2.a execução)
-- SELECT COUNT(*) FROM funcionalidade_tenant ft
--   JOIN funcionalidade f ON f.id = ft.id_funcionalidade
--  WHERE f.codigo = 'LOGIN_PASSKEY';
--    -- 0 (se a V28 foi antes do backend v1.1: confirma que nenhum ADMIN a ligou)
-- SELECT HEX(descricao), CHAR_LENGTH(descricao) FROM funcionalidade
--  WHERE codigo = 'LOGIN_PASSKEY';
--    -- acentos em UTF-8 (ex.: 'ã' = C3A3); CHAR_LENGTH 121 (<= 255)
