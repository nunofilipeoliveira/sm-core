package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import sm.core.data.UnificacaoPedidoData;
import sm.core.data.UnificacaoPreviewData;
import sm.core.data.UnificacaoResultadoData;
import sm.core.security.AcessoNegadoException;
import sm.core.security.ConflitoException;
import sm.core.security.PedidoInvalidoException;

/**
 * Unificacao de duas fichas de atleta (melhoria atletas-ativar-unificar, desenho §5.2):
 * tudo o que aponta para o secundario (b) passa para o principal (a), numa so transacao;
 * o secundario fica inativo e ligado ao principal em jogador_unificacao.
 *
 * ATENCAO: uma tabela nova que referencie jogador tem de entrar em TABELAS_CHAVE ou em
 * unifica() (tabelas simples); senao fica a apontar para a ficha inativa.
 */
@Component
public class UnificacaoJogadorHelper {

	private static final Logger log = LoggerFactory.getLogger(UnificacaoJogadorHelper.class);

	/** Campos da ficha (coluna -> rotulo), pela ordem da ficha. Os nomes de coluna so saem daqui. */
	static final Map<String, String> CAMPOS = new LinkedHashMap<>();
	static final Set<String> NUMERICOS = Set.of("data_nascimento", "nif", "licença");
	static {
		CAMPOS.put("nome", "Nome");
		CAMPOS.put("nome_completo", "Nome Completo");
		CAMPOS.put("data_nascimento", "Data Nascimento");
		CAMPOS.put("email", "Email");
		CAMPOS.put("telemovel", "Telemovel");
		CAMPOS.put("pai_nome", "Pai - Nome");
		CAMPOS.put("pai_email", "Pai - Email");
		CAMPOS.put("pai_telemovel", "Pai - Telemovel");
		CAMPOS.put("mae_nome", "Mãe - Nome");
		CAMPOS.put("mae_email", "Mãe - Email");
		CAMPOS.put("mae_telemovel", "Mãe - Telemovel");
		CAMPOS.put("morada", "Morada");
		CAMPOS.put("cidade", "Cidade");
		CAMPOS.put("codigo_postal", "Código Postal");
		CAMPOS.put("observacoes", "Observações");
		CAMPOS.put("numero", "Numero");
		CAMPOS.put("nif", "NIF");
		CAMPOS.put("cc", "CC");
		CAMPOS.put("licença", "Licença");
	}

	/** Tabela com chave em que os dois atletas podem colidir (D-D). */
	static final class Tabela {
		final String nome;
		final String rotulo;
		final String[] chave;
		/** condicao extra de descarte (parametro: a), ou "" */
		final String extra;

		Tabela(String nome, String rotulo, String extra, String... chave) {
			this.nome = nome;
			this.rotulo = rotulo;
			this.chave = chave;
			this.extra = extra;
		}

		String colisoesSql() {
			StringBuilder sb = new StringBuilder("select t.* from ").append(nome)
					.append(" t where t.id_jogador = ? and (exists (select 1 from ").append(nome)
					.append(" x where x.id_jogador = ?");
			for (String k : chave) {
				sb.append(" and x.").append(k).append(" = t.").append(k);
			}
			return sb.append(")").append(extra).append(")").toString();
		}

		String deleteSql() {
			StringBuilder sb = new StringBuilder("delete from ").append(nome).append(" where id_jogador = ?");
			for (String k : chave) {
				sb.append(" and ").append(k).append(" = ?");
			}
			return sb.toString();
		}
	}

	// ordem de execucao: presenca_fisico antes de presenca_jogador (a condicao extra le-a);
	// treino_fisico_excluido antes de treino_convocado (idem)
	static final List<Tabela> TABELAS_CHAVE = List.of(
			new Tabela("presenca_fisico", "Presenças no físico",
					" or exists (select 1 from presenca_jogador pa where pa.id_jogador = ? and pa.id_presenca = t.id_presenca)",
					"id_presenca", "id_treino"),
			new Tabela("presenca_jogador", "Presenças em treinos", "", "id_presenca"),
			new Tabela("jogo_jogador", "Jogos", "", "id_jogo"),
			new Tabela("treino_fisico_excluido", "Exclusões de físico",
					" or exists (select 1 from treino f inner join treino_convocado ca on ca.id_treino = f.id_treino_principal "
							+ "and ca.id_jogador = ? where f.id = t.id_treino)",
					"id_treino"),
			new Tabela("treino_ausencia", "Ausências indicadas (Micro Ciclo)", "", "id_treino"),
			new Tabela("treino_confirmacao", "Confirmações (Micro Ciclo)", "", "id_treino"),
			new Tabela("treino_convocado", "Convocatórias de treino (Micro Ciclo)", "", "id_treino"));

	private final DBUtils dbUtils;
	private final JogadorHelper jogadorHelper;
	private final ObjectMapper mapper = new ObjectMapper();

	public UnificacaoJogadorHelper(DBUtils dbUtils, JogadorHelper jogadorHelper) {
		this.dbUtils = dbUtils;
		this.jogadorHelper = jogadorHelper;
	}

	// ------------------------------------------------------------------ pre-visualizacao

	public UnificacaoPreviewData preview(int a, int b, int tenant) {
		if (a == b) {
			throw new PedidoInvalidoException("Escolha dois atletas diferentes.");
		}
		try (Connection conn = dbUtils.getConnection()) {
			Map<Integer, Map<String, String>> fichas = leFichas(conn, a, b, tenant, false);
			Map<String, String> fa = fichas.get(a);
			Map<String, String> fb = fichas.get(b);
			exigeNaoUnificados(conn, a, b, fichas);

			UnificacaoPreviewData p = new UnificacaoPreviewData();
			p.principal = ficha(a, fa);
			p.secundario = ficha(b, fb);
			Integer staffA = staffDe(conn, a, tenant);
			Integer staffB = staffDe(conn, b, tenant);
			p.principal.temStaff = staffA != null;
			p.secundario.temStaff = staffB != null;
			p.bloqueios.addAll(bloqueios(conn, a, b, staffA, staffB));

			// equipas finais
			PreparedStatement ps = conn.prepareStatement("select ee.id, ee.nome, e.descritivo, e.estado, "
					+ "max(eej.id_jogador = ?) tem_p, max(eej.id_jogador = ?) tem_s from escalao_epoca_jogador eej "
					+ "inner join escalao_epoca ee on ee.id = eej.id_escalao_epoca inner join epoca e on e.id = ee.id_epoca "
					+ "where eej.id_jogador in (?, ?) group by ee.id, ee.nome, e.descritivo, e.estado "
					+ "order by e.estado desc, e.descritivo desc, ee.nome");
			ps.setInt(1, a);
			ps.setInt(2, b);
			ps.setInt(3, a);
			ps.setInt(4, b);
			ResultSet rs = ps.executeQuery();
			while (rs.next()) {
				UnificacaoPreviewData.Equipa eq = new UnificacaoPreviewData.Equipa();
				eq.idEquipa = rs.getInt("id");
				eq.nome = rs.getString("nome");
				eq.epoca = rs.getString("descritivo");
				eq.epocaAtual = "1".equals(rs.getString("estado"));
				boolean tp = rs.getInt("tem_p") == 1;
				boolean tsec = rs.getInt("tem_s") == 1;
				eq.origem = tp && tsec ? "AMBOS" : tp ? "PRINCIPAL" : "SECUNDARIO";
				p.equipas.add(eq);
			}

			// contagens e conflitos das tabelas com chave
			int descartesTreino = 0;
			for (Tabela t : TABELAS_CHAVE) {
				List<Map<String, String>> s = colisoes(conn, t, a, b);
				int total = JogadorHelper.conta(conn, "select count(*) from " + t.nome + " where id_jogador = ?", b);
				p.contagens.add(contagem(t.nome, t.rotulo, total - s.size(), s.size()));
				if (t.nome.startsWith("treino_")) {
					descartesTreino += s.size();
				} else if (t.nome.equals("presenca_jogador")) {
					for (Map<String, String> linha : s) {
						p.conflitos.add(conflitoPresenca(conn, a, linha));
					}
				} else if (t.nome.equals("jogo_jogador")) {
					for (Map<String, String> linha : s) {
						p.conflitos.add(conflitoJogo(conn, linha));
					}
				}
			}
			if (descartesTreino > 0) {
				UnificacaoPreviewData.Conflito c = new UnificacaoPreviewData.Conflito();
				c.tipo = "TREINO";
				c.descricao = descartesTreino + " registo(s) do Micro Ciclo do secundário em treinos onde o principal já tem registo (fica o do principal).";
				p.conflitos.add(c);
			}
			for (int idEvento : substituicoesEntreOsDois(conn, a, b)) {
				UnificacaoPreviewData.Conflito c = new UnificacaoPreviewData.Conflito();
				c.tipo = "SUBSTITUICAO";
				c.id = idEvento;
				c.descricao = "Evento " + idEvento + ": substituição entre os dois atletas (passa a ter o principal nos dois lados).";
				p.conflitos.add(c);
			}

			// tabelas simples
			p.contagens.add(contagem("jogo_evento", "Eventos de jogo", JogadorHelper.conta(conn,
					"select count(*) from jogo_evento where id_jogador = ? or id_jogador_secundario = " + b, b), 0));
			p.contagens.add(contagem("indisponibilidade", "Indisponibilidades",
					JogadorHelper.conta(conn, "select count(*) from indisponibilidade where id_jogador = ?", b), 0));
			p.contagens.add(contagem("notificacao", "Notificações",
					JogadorHelper.conta(conn, "select count(*) from notificacao where id_jogador = ?", b), 0));
			Set<Integer> eqA = equipasDe(conn, a);
			Set<Integer> eqB = equipasDe(conn, b);
			Set<Integer> novas = new LinkedHashSet<>(eqB);
			novas.removeAll(eqA);
			p.contagens.add(contagem("escalao_epoca_jogador", "Equipas", novas.size(), eqB.size() - novas.size()));

			// campos diferentes
			for (Map.Entry<String, String> c : CAMPOS.entrySet()) {
				String va = fa.get(c.getKey());
				String vb = fb.get(c.getKey());
				if (iguais(c.getKey(), va, vb)) {
					continue;
				}
				UnificacaoPreviewData.Campo campo = new UnificacaoPreviewData.Campo();
				campo.campo = c.getKey();
				campo.rotulo = c.getValue();
				campo.principal = vazio(c.getKey(), va) ? "" : va.trim();
				campo.secundario = vazio(c.getKey(), vb) ? "" : vb.trim();
				campo.sugestao = sugestao(c.getKey(), va, vb);
				campo.juntar = "observacoes".equals(c.getKey());
				p.campos.add(campo);
			}

			// contas e convites
			Map<Integer, UnificacaoPreviewData.Conta> contas = contas(conn, a, b, tenant, false);
			p.contaPrincipal = contas.get(a);
			p.contaSecundario = contas.get(b);
			p.convitesSecundario = JogadorHelper.conta(conn, "select count(*) from utilizadores_ativar where id_jogador = ? "
					+ "and tenant_id = " + tenant + " and estado = '0'", b);

			// avisos
			if (!"1".equals(fa.get("estado"))) {
				p.avisos.add("A ficha que fica está inativa e continua inativa (reative-a depois, se for preciso).");
			}
			if (staffB != null && staffA == null) {
				p.avisos.add("A ficha de staff ligada ao secundário passa a ficar ligada ao principal.");
			}
			if (p.contaPrincipal != null && p.contaSecundario != null) {
				p.avisos.add("Os dois têm conta de atleta: só uma fica ligada. A outra é desativada e desligada do atleta.");
			} else if (p.contaSecundario != null) {
				p.avisos.add("A conta de atleta do secundário (" + p.contaSecundario.user + ") passa para o principal.");
			}
			if (p.convitesSecundario > 0) {
				p.avisos.add(p.contaPrincipal != null || p.contaSecundario != null
						|| JogadorHelper.conta(conn, "select count(*) from utilizadores_ativar where id_jogador = ? and tenant_id = "
								+ tenant + " and estado = '0'", a) > 0
										? "O convite pendente do secundário é cancelado."
										: "O convite pendente do secundário passa para o principal.");
			}
			p.avisos.add("A foto do secundário só é copiada se o principal não tiver foto.");
			Set<Integer> gr = grDe(conn, a, b, tenant);
			if (gr.contains(b) && !gr.contains(a)) {
				p.avisos.add("O secundário é guarda-redes: a ficha que fica passa a guarda-redes.");
			}
			return p;
		} catch (SQLException e) {
			log.error("preview | Erro SQL", e);
		}
		return null;
	}

	// ------------------------------------------------------------------ unificacao

	/**
	 * @return o resultado, ou null em erro de BD (rollback total). Erros de regra: 400/403/409.
	 */
	public UnificacaoResultadoData unifica(int a, int b, UnificacaoPedidoData p, int tenant, int idUtilizador) {
		// 0) validacao sem BD
		if (a == b) {
			throw new PedidoInvalidoException("Escolha dois atletas diferentes.");
		}
		if (p == null || !p.confirmacao) {
			throw new PedidoInvalidoException("Confirme que percebe que a unificação não se pode desfazer.");
		}
		Map<String, String> escolhas = p.campos == null ? Map.of() : p.campos;
		for (Map.Entry<String, String> e : escolhas.entrySet()) {
			if (!CAMPOS.containsKey(e.getKey())) {
				throw new PedidoInvalidoException("Campo desconhecido: " + e.getKey());
			}
			String v = e.getValue();
			boolean valido = "P".equals(v) || "S".equals(v) || ("JUNTAR".equals(v) && "observacoes".equals(e.getKey()));
			if (!valido) {
				throw new PedidoInvalidoException("Escolha inválida para " + CAMPOS.get(e.getKey()));
			}
		}
		if (p.contaFica != null && !"P".equals(p.contaFica) && !"S".equals(p.contaFica)) {
			throw new PedidoInvalidoException("Escolha inválida para a conta que fica.");
		}

		try (Connection conn = dbUtils.getConnection()) {
			conn.setAutoCommit(false);
			try {
				Map<String, Object> detalhe = new LinkedHashMap<>();
				detalhe.put("versao", 1);

				// 1) lock das fichas (por ordem de id) e 2) ja unificados
				Map<Integer, Map<String, String>> fichas = leFichas(conn, a, b, tenant, true);
				Map<String, String> fa = fichas.get(a);
				Map<String, String> fb = fichas.get(b);
				exigeNaoUnificados(conn, a, b, fichas);
				String nomeA = fa.get("nome");
				String nomeB = fb.get("nome");

				// 3) bloqueios
				Integer staffA = staffDe(conn, a, tenant);
				Integer staffB = staffDe(conn, b, tenant);
				List<String> bloqueios = bloqueios(conn, a, b, staffA, staffB);
				if (!bloqueios.isEmpty()) {
					throw new ConflitoException(bloqueios.get(0));
				}

				// 4) lock das contas e ficha final
				Map<Integer, UnificacaoPreviewData.Conta> contas = contas(conn, a, b, tenant, true);
				Map<String, String> finalA = new LinkedHashMap<>();
				Map<String, String> usadas = new LinkedHashMap<>();
				for (String c : CAMPOS.keySet()) {
					String escolha = escolhas.getOrDefault(c, sugestao(c, fa.get(c), fb.get(c)));
					usadas.put(c, escolha);
					String valor = "S".equals(escolha) ? fb.get(c)
							: "JUNTAR".equals(escolha) ? juntaObservacoes(fa.get(c), fb.get(c)) : fa.get(c);
					if (valor != null && valor.length() > 500) {
						throw new PedidoInvalidoException(
								"As observações juntas têm mais de 500 caracteres; escolha uma delas.");
					}
					finalA.put(c, valor);
				}

				// 5-7, 9-12) tabelas com chave: (S) -> (D) -> (U)
				Map<String, Object> contagens = new LinkedHashMap<>();
				Map<String, Object> descartados = new LinkedHashMap<>();
				UnificacaoResultadoData resultado = new UnificacaoResultadoData();
				resultado.idPrincipal = a;
				resultado.idSecundario = b;
				for (Tabela t : TABELAS_CHAVE) {
					if (t.nome.equals("treino_fisico_excluido")) {
						moveEventos(conn, a, b, detalhe, resultado, contagens); // 8) jogo_evento, entre jogo_jogador e os treinos
					}
					List<Map<String, String>> s = colisoes(conn, t, a, b);
					PreparedStatement del = conn.prepareStatement(t.deleteSql());
					for (Map<String, String> linha : s) {
						del.setInt(1, b);
						for (int i = 0; i < t.chave.length; i++) {
							del.setString(i + 2, linha.get(t.chave[i]));
						}
						del.addBatch();
						if (t.nome.equals("presenca_jogador")) {
							String texto = "Unificação de atletas | " + nomeB + " (" + b + ") unificado em " + nomeA + " (" + a
									+ "); linha removida: " + linha.get("estado") + ", motivo " + linha.get("motivo")
									+ ", classificação " + linha.get("classificacao");
							PresencaHelper.registaHistorico(conn, Integer.parseInt(linha.get("id_presenca")), idUtilizador,
									texto.length() > 500 ? texto.substring(0, 500) : texto);
						}
					}
					if (!s.isEmpty()) {
						del.executeBatch();
					}
					int movidas = actualiza(conn, "update " + t.nome + " set id_jogador = ? where id_jogador = ?", a, b);
					contagens.put(t.nome, Map.of("movidas", movidas, "descartadas", s.size()));
					descartados.put(t.nome, s);
					resultado.contagens.add(contagem(t.nome, t.rotulo, movidas, s.size()));
				}

				// 13-14) tabelas simples
				int n = actualiza(conn, "update indisponibilidade set id_jogador = ? where id_jogador = ?", a, b);
				contagens.put("indisponibilidade", Map.of("movidas", n, "descartadas", 0));
				resultado.contagens.add(contagem("indisponibilidade", "Indisponibilidades", n, 0));
				n = actualiza(conn, "update notificacao set id_jogador = ? where id_jogador = ?", a, b);
				contagens.put("notificacao", Map.of("movidas", n, "descartadas", 0));
				resultado.contagens.add(contagem("notificacao", "Notificações", n, 0));

				// 15) equipas (D-E)
				Set<Integer> eqA = equipasDe(conn, a);
				Set<Integer> eqB = equipasDe(conn, b);
				List<Integer> acrescentadas = new ArrayList<>();
				List<Integer> jaExistiam = new ArrayList<>();
				PreparedStatement ins = conn.prepareStatement(
						"insert into escalao_epoca_jogador (id_escalao_epoca, id_jogador) values (?, ?)");
				for (int eq : eqB) {
					if (eqA.contains(eq)) {
						jaExistiam.add(eq);
						continue;
					}
					ins.setInt(1, eq);
					ins.setInt(2, a);
					ins.executeUpdate();
					acrescentadas.add(eq);
				}
				PreparedStatement ps = conn.prepareStatement("delete from escalao_epoca_jogador where id_jogador = ?");
				ps.setInt(1, b);
				ps.executeUpdate();
				detalhe.put("equipas", Map.of("acrescentadas", acrescentadas, "jaExistiam", jaExistiam));
				resultado.contagens.add(contagem("escalao_epoca_jogador", "Equipas", acrescentadas.size(), jaExistiam.size()));

				// 16) staff
				if (staffB != null) {
					ps = conn.prepareStatement("update staff set id_jogador = ? where tenant_id = ? and id_jogador = ?");
					ps.setString(1, String.valueOf(a));
					ps.setInt(2, tenant);
					ps.setInt(3, b);
					ps.executeUpdate();
				}
				detalhe.put("staff", staffB == null ? null : Map.of("id", staffB));

				// 17) contas (a ordem respeita uq_utilizadores_id_jogador)
				UnificacaoPreviewData.Conta ca = contas.get(a);
				UnificacaoPreviewData.Conta cb = contas.get(b);
				Integer desativada = null;
				Integer fica = ca != null ? Integer.valueOf(ca.idUtilizador) : null;
				if (cb != null) {
					if (ca != null && !"S".equals(p.contaFica)) {
						desativaConta(conn, cb.idUtilizador, tenant);
						desativada = cb.idUtilizador;
					} else {
						if (ca != null) {
							desativaConta(conn, ca.idUtilizador, tenant);
							desativada = ca.idUtilizador;
						}
						ps = conn.prepareStatement("update utilizadores set id_jogador = ? where id = ? and tenant_id = ?");
						ps.setInt(1, a);
						ps.setInt(2, cb.idUtilizador);
						ps.setInt(3, tenant);
						ps.executeUpdate();
						fica = cb.idUtilizador;
					}
				}
				Map<String, Object> contasDet = new LinkedHashMap<>();
				contasDet.put("principal", ca == null ? null : ca.idUtilizador);
				contasDet.put("secundario", cb == null ? null : cb.idUtilizador);
				contasDet.put("fica", fica);
				contasDet.put("desativada", desativada);
				detalhe.put("contas", contasDet);

				// 18) convites
				int cancelados = 0;
				boolean aTemConvite = JogadorHelper.conta(conn, "select count(*) from utilizadores_ativar where id_jogador = ? "
						+ "and tenant_id = " + tenant + " and estado = '0'", a) > 0;
				if (fica != null || aTemConvite) {
					ps = conn.prepareStatement("update utilizadores_ativar set estado = '2' "
							+ "where id_jogador = ? and tenant_id = ? and estado = '0'");
					ps.setInt(1, b);
					ps.setInt(2, tenant);
					cancelados = ps.executeUpdate();
				}
				ps = conn.prepareStatement("update utilizadores_ativar set id_jogador = ? where id_jogador = ? and tenant_id = ?");
				ps.setInt(1, a);
				ps.setInt(2, b);
				ps.setInt(3, tenant);
				int movidos = ps.executeUpdate();
				detalhe.put("convites", Map.of("cancelados", cancelados, "movidos", movidos));

				// 19) ficha do principal: so as colunas que mudam
				StringBuilder set = new StringBuilder();
				List<String> mudam = new ArrayList<>();
				for (String c : CAMPOS.keySet()) {
					if (!java.util.Objects.equals(fa.get(c), finalA.get(c))) {
						set.append(set.length() == 0 ? "" : ", ").append("`").append(c).append("` = ?");
						mudam.add(c);
					}
				}
				if (!mudam.isEmpty()) {
					ps = conn.prepareStatement("update jogador set " + set + " where id = ? and tenant_id = ?");
					int i = 1;
					for (String c : mudam) {
						String v = finalA.get(c);
						if (v == null || (NUMERICOS.contains(c) && v.trim().isEmpty())) {
							ps.setNull(i++, java.sql.Types.VARCHAR);
						} else {
							ps.setString(i++, v);
						}
					}
					ps.setInt(i++, a);
					ps.setInt(i, tenant);
					ps.executeUpdate();
					for (String c : mudam) {
						jogadorHelper.registaHistorico(idUtilizador, a, conn, "Unificação | " + CAMPOS.get(c), fa.get(c),
								finalA.get(c));
					}
				}
				// Q12: basta um ser guarda-redes (fora da lista CAMPOS: a coluna e TINYINT, lida so pelo filtro)
				Set<Integer> gr = grDe(conn, a, b, tenant);
				if (gr.contains(b) && !gr.contains(a)) {
					ps = conn.prepareStatement("update jogador set guarda_redes = 1 where id = ? and tenant_id = ?");
					ps.setInt(1, a);
					ps.setInt(2, tenant);
					ps.executeUpdate();
					jogadorHelper.registaHistorico(idUtilizador, a, conn, "Unificação | Guarda-redes", "Não", "Sim");
					detalhe.put("guarda_redes", "principal passa a GR");
				}
				jogadorHelper.registaHistorico(idUtilizador, a, conn, "Unificação", nomeB + " (" + b + ")",
						"unificado nesta ficha");

				// 20) ficha do secundario: inativa, resto igual (auditoria)
				ps = conn.prepareStatement("update jogador set estado = '0' where id = ? and tenant_id = ?");
				ps.setInt(1, b);
				ps.setInt(2, tenant);
				ps.executeUpdate();
				if ("1".equals(fb.get("estado"))) {
					jogadorHelper.registaHistorico(idUtilizador, b, conn, "estado", "1", "0");
				}
				jogadorHelper.registaHistorico(idUtilizador, b, conn, "Unificado em", "", nomeA + " (" + a + ")");

				// 21) auditoria
				detalhe.put("principal", Map.of("id", a, "antes", fa, "depois", finalA));
				detalhe.put("secundario", Map.of("id", b, "ficha", fb, "estadoAntes", String.valueOf(fb.get("estado"))));
				detalhe.put("escolhas", usadas);
				detalhe.put("contagens", contagens);
				detalhe.put("descartados", descartados);
				ps = conn.prepareStatement("insert into jogador_unificacao (id_principal, id_secundario, data, id_utilizador, detalhe) "
						+ "values (?, ?, now(), ?, ?)");
				ps.setInt(1, a);
				ps.setInt(2, b);
				ps.setInt(3, idUtilizador);
				ps.setString(4, json(detalhe));
				ps.executeUpdate();

				// 22) commit
				conn.commit();
				return resultado;
			} catch (SQLException | RuntimeException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}
		} catch (SQLException e) {
			log.error("unifica | Erro SQL (rollback feito) principal=" + a + " secundario=" + b, e);
		}
		return null;
	}

	/** 8) jogo_evento: os dois lados do evento passam para o principal. */
	private void moveEventos(Connection conn, int a, int b, Map<String, Object> detalhe, UnificacaoResultadoData resultado,
			Map<String, Object> contagens) throws SQLException {
		detalhe.put("substituicoesEntreOsDois", substituicoesEntreOsDois(conn, a, b));
		int n = actualiza(conn, "update jogo_evento set id_jogador = ? where id_jogador = ?", a, b)
				+ actualiza(conn, "update jogo_evento set id_jogador_secundario = ? where id_jogador_secundario = ?", a, b);
		contagens.put("jogo_evento", Map.of("movidas", n, "descartadas", 0));
		resultado.contagens.add(contagem("jogo_evento", "Eventos de jogo", n, 0));
	}

	// ------------------------------------------------------------------ apoio (BD)

	/** Fichas dos dois, so do tenant; menos de 2 linhas = 403 (R11, R23). */
	private static Map<Integer, Map<String, String>> leFichas(Connection conn, int a, int b, int tenant, boolean lock)
			throws SQLException {
		PreparedStatement ps = conn.prepareStatement("select * from jogador where id in (?, ?) and tenant_id = ? order by id"
				+ (lock ? " for update" : ""));
		ps.setInt(1, a);
		ps.setInt(2, b);
		ps.setInt(3, tenant);
		Map<Integer, Map<String, String>> fichas = new LinkedHashMap<>();
		for (Map<String, String> linha : linhas(ps.executeQuery())) {
			fichas.put(Integer.parseInt(linha.get("id")), linha);
		}
		if (fichas.size() < 2) {
			throw new AcessoNegadoException();
		}
		return fichas;
	}

	private static void exigeNaoUnificados(Connection conn, int a, int b, Map<Integer, Map<String, String>> fichas)
			throws SQLException {
		PreparedStatement ps = conn.prepareStatement(
				"select id_secundario, id_principal from jogador_unificacao where id_secundario in (?, ?)");
		ps.setInt(1, a);
		ps.setInt(2, b);
		ResultSet rs = ps.executeQuery();
		if (rs.next()) {
			int sec = rs.getInt("id_secundario");
			int pri = rs.getInt("id_principal");
			String nomeSec = fichas.get(sec).get("nome");
			throw new ConflitoException(nomeSec + " (" + sec + ") já foi unificado noutra ficha (" + pri + ").");
		}
	}

	/** Ids (de a e b) que sao guarda-redes na ficha. */
	private static Set<Integer> grDe(Connection conn, int a, int b, int tenant) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(
				"select id from jogador where id in (?, ?) and tenant_id = ? and guarda_redes = 1");
		ps.setInt(1, a);
		ps.setInt(2, b);
		ps.setInt(3, tenant);
		ResultSet rs = ps.executeQuery();
		Set<Integer> gr = new java.util.HashSet<>();
		while (rs.next()) {
			gr.add(rs.getInt("id"));
		}
		return gr;
	}

	private static Integer staffDe(Connection conn, int idJogador, int tenant) throws SQLException {
		PreparedStatement ps = conn.prepareStatement("select id from staff where tenant_id = ? and id_jogador = ?");
		ps.setInt(1, tenant);
		ps.setInt(2, idJogador);
		ResultSet rs = ps.executeQuery();
		return rs.next() ? rs.getInt("id") : null;
	}

	/** Q8 (os dois com staff) e Q14 (jogo a decorrer). */
	private static List<String> bloqueios(Connection conn, int a, int b, Integer staffA, Integer staffB) throws SQLException {
		List<String> bloqueios = new ArrayList<>();
		if (staffA != null && staffB != null) {
			bloqueios.add("Os dois atletas têm ficha de staff. Unifique primeiro o staff.");
		}
		PreparedStatement ps = conn.prepareStatement("select g.id from jogo g inner join jogo_config c on c.id_jogo = g.id "
				+ "inner join jogo_jogador jj on jj.id_jogo = g.id where jj.id_jogador in (?, ?) and g.estado = 'INICIADO' "
				+ "and c.modo_registo = 'CRONOMETRO' and c.tempo_atual_segundos > 0 limit 1");
		ps.setInt(1, a);
		ps.setInt(2, b);
		ResultSet rs = ps.executeQuery();
		if (rs.next()) {
			bloqueios.add("Há um jogo a decorrer (jogo " + rs.getInt(1)
					+ ") com um destes atletas. Unifique depois de o jogo terminar.");
		}
		return bloqueios;
	}

	private static Map<Integer, UnificacaoPreviewData.Conta> contas(Connection conn, int a, int b, int tenant, boolean lock)
			throws SQLException {
		PreparedStatement ps = conn.prepareStatement("select id, user, estado, id_jogador from utilizadores "
				+ "where id_jogador in (?, ?) and tenant_id = ?" + (lock ? " for update" : ""));
		ps.setInt(1, a);
		ps.setInt(2, b);
		ps.setInt(3, tenant);
		ResultSet rs = ps.executeQuery();
		Map<Integer, UnificacaoPreviewData.Conta> contas = new LinkedHashMap<>();
		while (rs.next()) {
			UnificacaoPreviewData.Conta c = new UnificacaoPreviewData.Conta();
			c.idUtilizador = rs.getInt("id");
			c.user = rs.getString("user");
			String e = rs.getString("estado");
			c.estado = "1".equals(e) ? "ATIVA" : "2".equals(e) ? "AGUARDA_PASSWORD" : "DESATIVADA";
			contas.put(rs.getInt("id_jogador"), c);
		}
		return contas;
	}

	private static void desativaConta(Connection conn, int idUtilizador, int tenant) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(
				"update utilizadores set estado = '0', id_jogador = null where id = ? and tenant_id = ?");
		ps.setInt(1, idUtilizador);
		ps.setInt(2, tenant);
		ps.executeUpdate();
	}

	private static List<Map<String, String>> colisoes(Connection conn, Tabela t, int a, int b) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(t.colisoesSql());
		ps.setInt(1, b);
		ps.setInt(2, a);
		if (!t.extra.isEmpty()) {
			ps.setInt(3, a);
		}
		return linhas(ps.executeQuery());
	}

	private static List<Integer> substituicoesEntreOsDois(Connection conn, int a, int b) throws SQLException {
		PreparedStatement ps = conn.prepareStatement("select id from jogo_evento where (id_jogador = ? and id_jogador_secundario = ?) "
				+ "or (id_jogador = ? and id_jogador_secundario = ?)");
		ps.setInt(1, a);
		ps.setInt(2, b);
		ps.setInt(3, b);
		ps.setInt(4, a);
		ResultSet rs = ps.executeQuery();
		List<Integer> ids = new ArrayList<>();
		while (rs.next()) {
			ids.add(rs.getInt(1));
		}
		return ids;
	}

	private static Set<Integer> equipasDe(Connection conn, int idJogador) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(
				"select distinct id_escalao_epoca from escalao_epoca_jogador where id_jogador = ?");
		ps.setInt(1, idJogador);
		ResultSet rs = ps.executeQuery();
		Set<Integer> ids = new LinkedHashSet<>();
		while (rs.next()) {
			ids.add(rs.getInt(1));
		}
		return ids;
	}

	private static UnificacaoPreviewData.Conflito conflitoPresenca(Connection conn, int a, Map<String, String> linhaB)
			throws SQLException {
		PreparedStatement ps = conn.prepareStatement("select p.data, p.hora, ee.nome, pj.estado from presencas p "
				+ "left join escalao_epoca ee on ee.id = p.id_equipa "
				+ "left join presenca_jogador pj on pj.id_presenca = p.id and pj.id_jogador = ? where p.id = ? limit 1");
		ps.setInt(1, a);
		ps.setString(2, linhaB.get("id_presenca"));
		ResultSet rs = ps.executeQuery();
		UnificacaoPreviewData.Conflito c = new UnificacaoPreviewData.Conflito();
		c.tipo = "PRESENCA";
		c.id = Integer.parseInt(linhaB.get("id_presenca"));
		c.descricao = rs.next()
				? "Treino " + dataTexto(rs.getString("data")) + " " + rs.getString("hora") + " · " + rs.getString("nome")
						+ ": principal " + rs.getString("estado") + ", secundário " + linhaB.get("estado")
				: "Presença " + c.id;
		return c;
	}

	private static UnificacaoPreviewData.Conflito conflitoJogo(Connection conn, Map<String, String> linhaB) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(
				"select g.data, ee.nome from jogo g left join escalao_epoca ee on ee.id = g.equipa_id where g.id = ?");
		ps.setString(1, linhaB.get("id_jogo"));
		ResultSet rs = ps.executeQuery();
		UnificacaoPreviewData.Conflito c = new UnificacaoPreviewData.Conflito();
		c.tipo = "JOGO";
		c.id = Integer.parseInt(linhaB.get("id_jogo"));
		c.descricao = (rs.next() ? "Jogo " + rs.getString("data") + " · " + rs.getString("nome") : "Jogo " + c.id)
				+ ": os dois estão no jogo; fica a linha do principal (as estatísticas não se somam).";
		return c;
	}

	private static int actualiza(Connection conn, String sql, int a, int b) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(sql);
		ps.setInt(1, a);
		ps.setInt(2, b);
		return ps.executeUpdate();
	}

	/** Linhas como texto (rs.getString) para nao depender dos tipos de data no JSON. */
	private static List<Map<String, String>> linhas(ResultSet rs) throws SQLException {
		ResultSetMetaData md = rs.getMetaData();
		List<Map<String, String>> linhas = new ArrayList<>();
		while (rs.next()) {
			Map<String, String> linha = new LinkedHashMap<>();
			for (int i = 1; i <= md.getColumnCount(); i++) {
				linha.put(md.getColumnLabel(i), rs.getString(i));
			}
			linhas.add(linha);
		}
		return linhas;
	}

	private static UnificacaoPreviewData.Ficha ficha(int id, Map<String, String> f) {
		UnificacaoPreviewData.Ficha ficha = new UnificacaoPreviewData.Ficha();
		ficha.id = id;
		ficha.nome = f.get("nome");
		ficha.estado = "1".equals(f.get("estado")) ? "1" : "0";
		return ficha;
	}

	private static UnificacaoPreviewData.Contagem contagem(String tabela, String rotulo, int mover, int descartar) {
		UnificacaoPreviewData.Contagem c = new UnificacaoPreviewData.Contagem();
		c.tabela = tabela;
		c.rotulo = rotulo;
		c.mover = mover;
		c.descartar = descartar;
		return c;
	}

	private String json(Object o) {
		try {
			return mapper.writeValueAsString(o);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("detalhe da unificação", e);
		}
	}

	private static String dataTexto(String yyyymmdd) {
		return yyyymmdd != null && yyyymmdd.length() == 8
				? yyyymmdd.substring(6) + "/" + yyyymmdd.substring(4, 6) + "/" + yyyymmdd.substring(0, 4)
				: String.valueOf(yyyymmdd);
	}

	// ------------------------------------------------------------------ funcoes puras

	static boolean vazio(String c, String v) {
		return v == null || v.trim().isEmpty() || (NUMERICOS.contains(c) && v.trim().equals("0"));
	}

	static boolean iguais(String c, String x, String y) {
		return (vazio(c, x) && vazio(c, y)) || (x != null && y != null && x.trim().equals(y.trim()));
	}

	static String sugestao(String c, String a, String b) {
		return vazio(c, a) && !vazio(c, b) ? "S" : "P";
	}

	static String juntaObservacoes(String a, String b) {
		boolean va = a == null || a.trim().isEmpty();
		boolean vb = b == null || b.trim().isEmpty();
		if (va) {
			return vb ? a : b.trim();
		}
		return vb ? a.trim() : a.trim() + "\n" + b.trim();
	}

	/** Auto-verificacao das funcoes puras e do SQL gerado (sem BD). */
	public static void main(String[] args) {
		confirma(vazio("nif", "0"), "nif 0 e vazio");
		confirma(vazio("nome", " "), "nome em branco e vazio");
		confirma(!vazio("nome", "x"), "nome x nao e vazio");
		confirma(!vazio("numero", "0"), "numero 0 nao e vazio (nao numerico)");
		confirma("S".equals(sugestao("nif", "0", "123")), "sugere secundario quando principal vazio");
		confirma("P".equals(sugestao("nome", "A", "B")), "sugere principal quando os dois tem valor");
		confirma("P".equals(sugestao("nome", "", "")), "sugere principal quando os dois vazios");
		confirma("b".equals(juntaObservacoes("", "b")), "junta: so b");
		confirma("a".equals(juntaObservacoes("a ", null)), "junta: so a");
		confirma("a\nb".equals(juntaObservacoes("a", "b")), "junta: os dois");
		confirma(iguais("licença", null, "0"), "licenca null e 0 iguais");
		confirma(!iguais("nome", "A", "B"), "nomes diferentes");
		Tabela pf = TABELAS_CHAVE.get(0);
		confirma(pf.deleteSql().equals("delete from presenca_fisico where id_jogador = ? and id_presenca = ? and id_treino = ?"),
				"delete com chave composta");
		confirma(TABELAS_CHAVE.get(1).colisoesSql().equals("select t.* from presenca_jogador t where t.id_jogador = ? and "
				+ "(exists (select 1 from presenca_jogador x where x.id_jogador = ? and x.id_presenca = t.id_presenca))"),
				"colisoes presenca_jogador");
		confirma(pf.colisoesSql().contains(") or exists (select 1 from presenca_jogador pa"), "extra presenca_fisico");
		System.out.println("UnificacaoJogadorHelper self-check OK");
	}

	private static void confirma(boolean parmCondicao, String parmCaso) {
		if (!parmCondicao) {
			throw new IllegalStateException("self-check falhou: " + parmCaso);
		}
	}
}
