package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import sm.core.data.CompeticaoData;
import sm.core.data.ConvocatoriaData;
import sm.core.data.JogadorConvocado;
import sm.core.data.JogadorJogo;
import sm.core.data.JogoConfigData;
import sm.core.data.JogoData;

@Component
public class JogoHelper {

	private static final Logger log = LoggerFactory.getLogger(JogoHelper.class);

	private final DBUtils dbUtils;

	@Autowired
	private IndisponibilidadeHelper indisponibilidadeHelper;

	@Autowired
	private NotificacaoHelper notificacaoHelper;

	@Autowired
	private WahaNotificacaoHelper wahaNotificacaoHelper;

	public JogoHelper(DBUtils dbUtils) {
		this.dbUtils = dbUtils;
	}

public ArrayList<JogoData> getAllJogosByEquipa(int parmEquipaID) {

		
		ArrayList<JogoData> jogos = new ArrayList<>();

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select jogo.id,epoca_id,equipa_id,tipoEquipa,Data,Hora,local,golos_equipa,equipa_adv_id, clube.nome , tipoEquipa_adv,golos_equipa_adv,tipo_local,competicao_id, competicao_descritivo, arbitro_1,arbitro_2,estado, hora_concentracao, jogo.obs, jogo.numeroJogo \r\n" + //
												"From jogo\r\n" + //
												"inner join clube on clube.id=equipa_adv_id where EQUIPA_ID=? order by data, hora");

			preparedStatement.setInt(1, parmEquipaID);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				JogoData jogo = new JogoData(rs.getInt("id"), rs.getInt("epoca_id"), rs.getInt("equipa_id"),
						rs.getString("tipoEquipa"), rs.getString("data"), rs.getString("hora"), rs.getString("local"),
						rs.getInt("golos_equipa"), rs.getInt("equipa_adv_id"), rs.getString("tipoEquipa_adv"),
						rs.getString("clube.nome"), rs.getInt("golos_equipa_adv"), rs.getString("tipo_local"), rs.getInt("competicao_id"),
						rs.getString("competicao_descritivo"), rs.getString("arbitro_1"), rs.getString("arbitro_2"), rs.getString("estado"),
						rs.getString("hora_concentracao"), rs.getString("jogo.obs"), rs.getString("numeroJogo"));

				jogos.add(jogo);
			}

			return jogos;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}


	public ArrayList<CompeticaoData> getAllCompeticoes() {

		
		ArrayList<CompeticaoData> competicoes = new ArrayList<>();

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select id,nome from competicao");

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				CompeticaoData competicao = new CompeticaoData(rs.getInt("id"), rs.getString("nome"));

				competicoes.add(competicao);
			}

			return competicoes;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}	

	public boolean createJogo(JogoData jogo) {

		
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("INSERT INTO jogo (epoca_id, equipa_id, tipoequipa, data, hora, local, golos_equipa, equipa_adv_id, tipoequipa_adv, golos_equipa_adv, tipo_local, competicao_id, competicao_descritivo, arbitro_1, arbitro_2, estado, hora_concentracao, obs, numerojogo) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
							java.sql.Statement.RETURN_GENERATED_KEYS);

			preparedStatement.setInt(1, jogo.getEpoca_id());
			preparedStatement.setInt(2, jogo.getEquipa_id());
			preparedStatement.setString(3, jogo.getTipoEquipa());
			preparedStatement.setString(4, jogo.getData());
			preparedStatement.setString(5, jogo.getHora());
			preparedStatement.setString(6, jogo.getLocal());
			preparedStatement.setInt(7, jogo.getGolos_equipa());
			preparedStatement.setInt(8, jogo.getEquipa_adv_id());
			preparedStatement.setString(9, jogo.getTipoEquipa_adv());
			preparedStatement.setInt(10, jogo.getGolos_equipa_adv());
			preparedStatement.setString(11, jogo.getTipo_local().substring(0, 1));
			preparedStatement.setInt(12, jogo.getCompeticao_id());
			preparedStatement.setString(13, jogo.getCompeticao_nome());
			preparedStatement.setString(14, jogo.getArbitro_1());
			preparedStatement.setString(15, jogo.getArbitro_2());
			preparedStatement.setString(16, jogo.getEstado());
			preparedStatement.setString(17, calculaHoraConcentracao(jogo.getHora()));
			preparedStatement.setString(18, jogo.getObs());
			preparedStatement.setString(19, jogo.getNumeroJogo());


			//obter ID quando realiza o insert
			int rowsAffected = preparedStatement.executeUpdate();
			ResultSet rsId = preparedStatement.getGeneratedKeys();
			if (rsId.next()) {
				jogo.setId(rsId.getInt(1));
			}

			// Indisponibilidades (Z8): numa transacao propria; uma falha nao anula a criacao do jogo (R-4)
			if (jogo.getId() > 0) {
				try {
					conn.setAutoCommit(false);
					indisponibilidadeHelper.sincronizaJogo(conn, jogo.getId(), null);
					conn.commit();
				} catch (SQLException e) {
					log.error("createJogo | jogo:" + jogo.getId() + " | Erro na sincronização das indisponibilidades", e);
					conn.rollback();
				} finally {
					conn.setAutoCommit(true);
				}
			}

			return rowsAffected > 0;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return false;
	}

	/** Indisponibilidades (Z6): id_jogador -> estado, do pedido de gravação. */
	private static Map<Integer, String> estados(ArrayList<JogadorJogo> parmJogadores) {
		Map<Integer, String> pedido = new HashMap<>();
		for (JogadorJogo jogador : parmJogadores) {
			pedido.put(jogador.getId_jogador(), jogador.getEstado());
		}
		return pedido;
	}

	public static String calculaHoraConcentracao(String horaJogo) {
    DateTimeFormatter formatter = DateTimeFormatter.ofPattern("HH:mm");
    LocalTime hora = LocalTime.parse(horaJogo, formatter);
    return hora.minusHours(1).format(formatter);
}

	public boolean updateJogo(JogoData jogo) {

		
		try (Connection conn = dbUtils.getConnection()) {
			// Importante: em modo NORMAL, este método apaga TODAS as linhas de
			// jogo_jogador e reinsere-as de seguida (ver mais abaixo). Sem uma
			// transação, se o DELETE for feito com sucesso (e autocommitado de
			// imediato) e a seguir UM ÚNICO INSERT falhar (ex: dados inconsistentes
			// para um jogador em concreto), ficamos com a tabela sem linhas para
			// esse jogo — os jogadores "desaparecem" do jogo, mesmo a atualização
			// dos restantes campos do jogo tendo sido feita. Ao desativar o
			// autocommit e só fazer commit no final (com rollback em caso de erro),
			// garantimos que ou fica tudo gravado, ou nada é alterado.
			conn.setAutoCommit(false);
			PreparedStatement preparedStatement = conn
					.prepareStatement("UPDATE jogo SET epoca_id = ?, equipa_id = ?, tipoequipa = ?, data = ?, hora = ?, local = ?, golos_equipa = ?, equipa_adv_id = ?, tipoequipa_adv = ?, golos_equipa_adv = ?, tipo_local = ?, competicao_id = ?, competicao_descritivo=?, arbitro_1 = ?, arbitro_2 = ?, estado = ?, hora_concentracao = ?, obs = ?, numerojogo=? WHERE id = ?");

			preparedStatement.setInt(1, jogo.getEpoca_id());
			preparedStatement.setInt(2, jogo.getEquipa_id());
			preparedStatement.setString(3, jogo.getTipoEquipa());
			preparedStatement.setString(4, jogo.getData());
			preparedStatement.setString(5, jogo.getHora());
			preparedStatement.setString(6, jogo.getLocal());
			preparedStatement.setInt(7, jogo.getGolos_equipa());
			preparedStatement.setInt(8, jogo.getEquipa_adv_id());
			preparedStatement.setString(9, jogo.getTipoEquipa_adv());
			preparedStatement.setInt(10, jogo.getGolos_equipa_adv());
			preparedStatement.setString(11, jogo.getTipo_local().substring(0, 1));
			preparedStatement.setInt(12, jogo.getCompeticao_id());
			preparedStatement.setString(13, jogo.getCompeticao_nome());
			preparedStatement.setString(14, jogo.getArbitro_1());
			preparedStatement.setString(15, jogo.getArbitro_2());
			preparedStatement.setString(16, jogo.getEstado());
			preparedStatement.setString(17, jogo.getHora_concentracao());
			preparedStatement.setString(18, jogo.getObs());	
			preparedStatement.setString(19, jogo.getNumeroJogo());	
			preparedStatement.setInt(20, jogo.getId());

			int rowsAffected = preparedStatement.executeUpdate();
			preparedStatement.close();

			if(jogo.getJogadores()!=null && !jogo.getJogadores().isEmpty()) {
				// Jogos registados em modo CRONÓMETRO têm as estatísticas, o "5 inicial",
				// quem está em campo e o tempo de jogo mantidos ao vivo, evento a evento,
				// diretamente na base de dados (ver JogoCronometroHelper). O array de
				// jogadores que chega aqui, nesse modo, não é sincronizado em tempo real
				// com esses eventos e pode estar desatualizado (tipicamente com os valores
				// que tinha quando a página foi carregada) — por isso NÃO se pode apagar e
				// recriar as linhas de jogo_jogador como se faz no modo normal, sob pena de
				// apagar tudo o que já estava corretamente registado durante o jogo.
				if (isModoCronometro(conn, jogo.getId())) {
					atualizarFichaJogadoresPreservandoCronometro(conn, jogo);
				} else {
					//Atualizar convocatória se existirem jogadores associados
					PreparedStatement deleteStatement = conn
							.prepareStatement("DELETE FROM jogo_jogador WHERE id_jogo = ?");
					deleteStatement.setInt(1, jogo.getId());
					deleteStatement.executeUpdate();
					deleteStatement.close();
					try (PreparedStatement insertStatement = conn
							.prepareStatement("INSERT INTO jogo_jogador (id_jogo, id_jogador, capitao, numero, amarelo, azul, vermelho, golo_p, golo_ld, golo_pp, golo_up, golo_normal, golo_s_p, golo_s_ld, golo_s_up, golo_s_pp, golo_s_normal, estado, obs, faltas, assistencias, recuperacoes_bola, perdas_bola, remates, penalty_falhado, penalty_defesa, ld_falhado, ld_defesa, gr, titular, em_campo, tempo_jogo_segundos, excluido_ate_segundos) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
						for(JogadorJogo jogador : jogo.getJogadores()) {
							insertStatement.setInt(1, jogo.getId());
							insertStatement.setInt(2, jogador.getId_jogador());
							insertStatement.setBoolean(3, jogador.getCapitao());
							insertStatement.setInt(4, jogador.getNumero());
							insertStatement.setInt(5, jogador.getAmarelo());
							insertStatement.setInt(6, jogador.getAzul());
							insertStatement.setInt(7, jogador.getVermelho());
							insertStatement.setInt(8, jogador.getGolos_p());
							insertStatement.setInt(9, jogador.getGolos_ld());
							insertStatement.setInt(10, jogador.getGolos_pp());
							insertStatement.setInt(11, jogador.getGolos_up());
							insertStatement.setInt(12, jogador.getGolos_normal());
							insertStatement.setInt(13, jogador.getGolos_s_p());
							insertStatement.setInt(14, jogador.getGolos_s_ld());
							insertStatement.setInt(15, jogador.getGolos_s_up());
							insertStatement.setInt(16, jogador.getGolos_s_pp());
							insertStatement.setInt(17, jogador.getGolos_s_normal());
							insertStatement.setString(18, jogador.getEstado());
							insertStatement.setString(19, jogador.getObs());
							insertStatement.setInt(20, jogador.getFaltas());
							insertStatement.setInt(21, jogador.getAssistencias());
							insertStatement.setInt(22, jogador.getRecuperacoes_bola());
							insertStatement.setInt(23, jogador.getPerdas_bola());
							insertStatement.setInt(24, jogador.getRemates());
							insertStatement.setInt(25, jogador.getPenalty_falhado());
							insertStatement.setInt(26, jogador.getPenalty_defesa());
							insertStatement.setInt(27, jogador.getLd_falhado());
							insertStatement.setInt(28, jogador.getLd_defesa());
							insertStatement.setBoolean(29, jogador.isGr());
							insertStatement.setBoolean(30, jogador.isTitular());
							insertStatement.setBoolean(31, jogador.getEmCampo());
							insertStatement.setInt(32, jogador.getTempoJogoSegundos());
							if (jogador.getExcluidoAteSegundos() != null) {
								insertStatement.setInt(33, jogador.getExcluidoAteSegundos());
							} else {
								insertStatement.setNull(33, java.sql.Types.INTEGER);
							}
							insertStatement.executeUpdate();
						}
					}
				}
			}

			// Indisponibilidades (Z6): junção com o pedido (sem lista: nada foi apagado) e
			// aplicar/retirar pela data nova, na mesma transação
			indisponibilidadeHelper.sincronizaJogo(conn, jogo.getId(),
					jogo.getJogadores() != null && !jogo.getJogadores().isEmpty() ? estados(jogo.getJogadores()) : null);

			// Só agora, com o UPDATE ao jogo e o DELETE+INSERT dos jogadores (quando
			// aplicável) feitos com sucesso, é que confirmamos tudo em conjunto.
			conn.commit();
			return rowsAffected > 0;

		} catch (SQLException e) {
			log.error("updateJogo | Erro ao atualizar jogo, a fazer rollback", e);
			try (Connection conn = dbUtils.getConnection()) {
				conn.rollback();
			} catch (SQLException ignored) {
				// já não há muito a fazer aqui; o objetivo é apenas não deixar a
				// transação pendurada num estado indefinido.
			}
			return false;
		}
	}


	/**
	 * Indica se o jogo está registado em modo CRONÓMETRO (ver jogo_config). Nesse
	 * modo, os dados por jogador em jogo_jogador (estatísticas, 5 inicial, em
	 * campo, tempo de jogo) são mantidos ao vivo pelo JogoCronometroHelper e não
	 * podem ser substituídos por um "guardar registo" genérico.
	 */
	private boolean isModoCronometro(Connection conn, int idJogo) throws SQLException {
		PreparedStatement ps = conn.prepareStatement("SELECT modo_registo FROM jogo_config WHERE id_jogo = ?");
		ps.setInt(1, idJogo);
		ResultSet rs = ps.executeQuery();
		boolean cronometro = false;
		if (rs.next()) {
			cronometro = "CRONOMETRO".equalsIgnoreCase(rs.getString("modo_registo"));
		}
		rs.close();
		ps.close();
		return cronometro;
	}

	/**
	 * Atualiza só os campos "de ficha" de cada jogador (capitão, número, GR, estado
	 * da convocatória, observações) sem tocar em estatísticas, 5 inicial, em campo,
	 * tempo de jogo ou exclusão — esses ficam exatamente como o cronómetro os
	 * deixou. Se um jogador ainda não tiver linha em jogo_jogador (ex: adicionado
	 * agora à convocatória), cria uma nova, com as estatísticas a começar do zero
	 * e o GR do pedido ou, se convocado, o da ficha.
	 */
	private void atualizarFichaJogadoresPreservandoCronometro(Connection conn, JogoData jogo) throws SQLException {
		PreparedStatement update = conn.prepareStatement(
				"UPDATE jogo_jogador SET capitao = ?, numero = ?, estado = ?, obs = ?, gr = ? WHERE id_jogo = ? AND id_jogador = ?");
		PreparedStatement insert = conn.prepareStatement(
				"INSERT INTO jogo_jogador (id_jogo, id_jogador, capitao, numero, estado, obs, gr) VALUES (?, ?, ?, ?, ?, ?, ?)");
		PreparedStatement grFicha = conn.prepareStatement("SELECT guarda_redes FROM jogador WHERE id = ?");
		for (JogadorJogo jogador : jogo.getJogadores()) {
			update.setBoolean(1, jogador.getCapitao());
			update.setInt(2, jogador.getNumero());
			update.setString(3, jogador.getEstado());
			update.setString(4, jogador.getObs());
			update.setBoolean(5, jogador.isGr());
			update.setInt(6, jogo.getId());
			update.setInt(7, jogador.getId_jogador());
			int linhas = update.executeUpdate();
			if (linhas == 0) {
				boolean gr = jogador.isGr();
				if (!gr && "CONVOCADO".equals(jogador.getEstado())) {
					grFicha.setInt(1, jogador.getId_jogador());
					try (ResultSet rs = grFicha.executeQuery()) {
						gr = rs.next() && rs.getBoolean("guarda_redes");
					}
				}
				insert.setInt(1, jogo.getId());
				insert.setInt(2, jogador.getId_jogador());
				insert.setBoolean(3, jogador.getCapitao());
				insert.setInt(4, jogador.getNumero());
				insert.setString(5, jogador.getEstado());
				insert.setString(6, jogador.getObs());
				insert.setBoolean(7, gr);
				insert.executeUpdate();
			}
		}
		update.close();
		insert.close();
		grFicha.close();
	}

	public boolean deleteJogo(int id) {

		
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("DELETE FROM jogo WHERE id = ?");

			preparedStatement.setInt(1, id);

			int rowsAffected = preparedStatement.executeUpdate();
			return rowsAffected > 0;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return false;
	}

	public JogoData getJogoById(int id) {

		
		JogoData jogo = null;

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select jogo.id,epoca_id,equipa_id,tipoequipa,data,hora,local,golos_equipa,equipa_adv_id, clube.nome , tipoequipa_adv,golos_equipa_adv,tipo_local,competicao_id, competicao_descritivo, arbitro_1,arbitro_2,estado, hora_concentracao, obs, numerojogo \r\n" + //
												"From jogo\r\n" + //
												"inner join clube on clube.id=equipa_adv_id where jogo.id=? ");

			preparedStatement.setInt(1, id);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			if (rs.next()) {

				jogo = new JogoData(rs.getInt("id"), rs.getInt("epoca_id"), rs.getInt("equipa_id"),
						rs.getString("tipoequipa"), rs.getString("data"), rs.getString("hora"), rs.getString("local"),
						rs.getInt("golos_equipa"), rs.getInt("equipa_adv_id"), rs.getString("tipoequipa_adv"),
						rs.getString("clube.nome"), rs.getInt("golos_equipa_adv"), rs.getString("tipo_local"), rs.getInt("competicao_id"),
						rs.getString("competicao_descritivo"), rs.getString("arbitro_1"), rs.getString("arbitro_2"), rs.getString("estado"), rs.getString("hora_concentracao"), rs.getString("obs"), rs.getString("numeroJogo") );

			
				
			}

			
			
			PreparedStatement psJogadores =conn.prepareStatement("SELECT *" +
									  "FROM jogo_jogador jj " +
									  "INNER JOIN jogador j ON jj.id_jogador = j.id " +
									  "WHERE jj.id_jogo = ?");
			psJogadores.setInt(1, id);
			ResultSet rsJogadores = psJogadores.executeQuery();	
			ArrayList<JogadorJogo> listaJogadores = new ArrayList<>();
			while (rsJogadores.next()) {
				JogadorJogo jogador = new JogadorJogo(
					rsJogadores.getInt("id_jogador"),
					rsJogadores.getString("nome"),
					rsJogadores.getBoolean("capitao"),
					rsJogadores.getInt("numero"),
					rsJogadores.getInt("amarelo"),
					rsJogadores.getInt("azul"),
					rsJogadores.getInt("vermelho"),
					rsJogadores.getInt("golo_p"),
					rsJogadores.getInt("golo_ld"),
					rsJogadores.getInt("golo_pp"),
					rsJogadores.getInt("golo_up"),
					rsJogadores.getInt("golo_normal"),
					rsJogadores.getInt("golo_s_p"),
					rsJogadores.getInt("golo_s_ld"),
					rsJogadores.getInt("golo_s_up"),
					rsJogadores.getInt("golo_s_pp"),
					rsJogadores.getInt("golo_s_normal"),
					rsJogadores.getString("estado"),
					rsJogadores.getString("obs"),
					rsJogadores.getInt("faltas"),
					rsJogadores.getInt("assistencias"),
					rsJogadores.getInt("recuperacoes_bola"),
					rsJogadores.getInt("perdas_bola"),
					rsJogadores.getInt("remates"),
					rsJogadores.getInt("penalty_falhado"),
					rsJogadores.getInt("penalty_defesa"),
					rsJogadores.getInt("ld_falhado"),
					rsJogadores.getInt("ld_defesa"),
					rsJogadores.getString("Licença"),
					rsJogadores.getBoolean("gr")	
				);
				jogador.setTitular(rsJogadores.getBoolean("titular"));
				jogador.setEmCampo(rsJogadores.getBoolean("em_campo"));
				jogador.setTempoJogoSegundos(rsJogadores.getInt("tempo_jogo_segundos"));
				jogador.setGuarda_redes(rsJogadores.getBoolean("guarda_redes"));
				Object excluidoAte = rsJogadores.getObject("excluido_ate_segundos");
				jogador.setExcluidoAteSegundos(excluidoAte != null ? rsJogadores.getInt("excluido_ate_segundos") : null);
				listaJogadores.add(jogador);
			}
			
			jogo.setJogadores(listaJogadores);

			// carregar a configuração do jogo (modo normal / cronómetro)
			PreparedStatement psConfig = conn.prepareStatement("SELECT id, id_jogo, modo_registo, duracao_parte_minutos, numero_partes, num_jogadores_iniciais, duracao_exclusao_azul_segundos, tempo_atual_segundos FROM jogo_config WHERE id_jogo = ?");
			psConfig.setInt(1, id);
			ResultSet rsConfig = psConfig.executeQuery();
			if (rsConfig.next()) {
				JogoConfigData config = new JogoConfigData(rsConfig.getInt("id"), rsConfig.getInt("id_jogo"), rsConfig.getString("modo_registo"),
						rsConfig.getInt("duracao_parte_minutos"), rsConfig.getInt("numero_partes"), rsConfig.getInt("num_jogadores_iniciais"),
						rsConfig.getInt("duracao_exclusao_azul_segundos"), rsConfig.getInt("tempo_atual_segundos"));
				jogo.setConfig(config);
			}
			rsConfig.close();
			psConfig.close();


			return jogo;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;


	}

	/** Os jogadores com estado CONVOCADO no jogo (os INDISPONÍVEL não contam). */
	private static java.util.Set<Integer> convocadosJogo(Connection conn, int parmIdJogo) throws SQLException {
		java.util.Set<Integer> ids = new java.util.HashSet<>();
		try (PreparedStatement ps = conn.prepareStatement(
				"select id_jogador from jogo_jogador where id_jogo = ? and estado = 'CONVOCADO'")) {
			ps.setInt(1, parmIdJogo);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					ids.add(rs.getInt(1));
				}
			}
		}
		return ids;
	}

	/**
	 * Avisa (CONVOCATORIA_JOGO) as contas de atleta dos jogadores que passaram a estar convocados, so em jogos de hoje
	 * em diante. Na transacao de quem chama; um erro aqui fica no log e nao impede gravar a convocatoria.
	 *
	 * @return o evento WAHA dos novos convocados (a agendar depois do commit), ou null
	 */
	private WahaNotificacaoHelper.Evento notificaNovosConvocados(Connection conn, int parmIdJogo,
			java.util.Set<Integer> parmAntes) {
		try {
			java.util.Set<Integer> novos = convocadosJogo(conn, parmIdJogo);
			novos.removeAll(parmAntes);
			if (novos.isEmpty()) {
				return null;
			}
			String texto;
			int tenant;
			Map<String, String> comuns;
			String descricao;
			try (PreparedStatement ps = conn.prepareStatement("select j.`data`, j.hora, j.tipo_local, c.nome as nome_adv, "
					+ "coalesce(nullif(ee.nome, ''), es.nome) as nome_equipa, e.tenant_id from jogo j "
					+ "inner join escalao_epoca ee on ee.id = j.equipa_id left join escalao es on es.id = ee.id_escalao "
					+ "inner join epoca e on e.id = ee.id_epoca left join clube c on c.id = j.equipa_adv_id "
					+ "where j.id = ? and j.`data` >= curdate()")) {
				ps.setInt(1, parmIdJogo);
				try (ResultSet rs = ps.executeQuery()) {
					if (!rs.next()) {
						return null; // jogo passado (ou inexistente): sem aviso
					}
					java.time.LocalDate data = rs.getDate("data").toLocalDate();
					String hora = rs.getString("hora");
					String adv = rs.getString("nome_adv");
					String local = "C".equalsIgnoreCase(rs.getString("tipo_local")) ? " (casa)"
							: "F".equalsIgnoreCase(rs.getString("tipo_local")) ? " (fora)" : "";
					texto = "Foste convocado para o jogo " + (rs.getString("nome_equipa") == null ? "" : rs.getString("nome_equipa") + " ")
							+ "de " + String.format("%02d/%02d", data.getDayOfMonth(), data.getMonthValue())
							+ (hora != null && !hora.isBlank() ? " às " + (hora.length() > 5 ? hora.substring(0, 5) : hora) : "")
							+ (adv != null && !adv.isBlank() ? ", contra " + adv : "") + local;
					tenant = rs.getInt("tenant_id");
					int ymd = data.getYear() * 10000 + data.getMonthValue() * 100 + data.getDayOfMonth();
					comuns = WahaNotificacaoHelper.valores("equipa", rs.getString("nome_equipa"), "data",
							MicroCicloHelper.dia(ymd), "hora", hora == null || hora.isBlank() ? ""
									: hora.length() > 5 ? hora.substring(0, 5) : hora,
							"adversario", adv, "local", local.isEmpty() ? "" : local.substring(2, local.length() - 1));
					descricao = "Jogo " + MicroCicloHelper.ddmm(ymd)
							+ (rs.getString("nome_equipa") == null ? "" : " " + rs.getString("nome_equipa"));
				}
			}
			Map<Integer, java.util.List<Integer>> contas = MicroCicloHelper.contasAtleta(conn, tenant, novos);
			java.util.List<Integer> destinatarios = new ArrayList<>();
			contas.values().forEach(destinatarios::addAll);
			notificacaoHelper.cria(conn, destinatarios, FuncionalidadeHelper.MICRO_CICLO, "CONVOCATORIA_JOGO", null, null, texto);
			// WAHA (B7): todos os novos convocados (tambem sem conta); a lista decide quem recebe
			Map<Integer, Map<String, String>> porAtleta = new java.util.LinkedHashMap<>();
			novos.forEach(j -> porAtleta.put(j, Map.of()));
			return new WahaNotificacaoHelper.Evento(tenant, "CONVOCATORIA_JOGO", parmIdJogo, descricao, null, comuns,
					porAtleta, null, Map.of(), Map.of());
		} catch (SQLException | RuntimeException e) {
			log.warn("JogoHelper | notificaNovosConvocados | jogo:{} | {}", parmIdJogo, e.getMessage());
			return null;
		}
	}

	public boolean salvarConvocatoria(ConvocatoriaData convocatoriaData) {

    Connection conn = null;
    PreparedStatement deleteStatement = null;
    PreparedStatement selectStatement = null;
    PreparedStatement insertStatement = null;

    try {
        conn = dbUtils.getConnection();
        conn.setAutoCommit(false);
        // Notificacao ao atleta: quem ja estava convocado antes desta gravacao nao volta a ser avisado
        java.util.Set<Integer> convocadosAntes = convocadosJogo(conn, convocatoriaData.getId());

        // Primeiro, eliminar convocatória existente para o jogo, se houver
        deleteStatement = conn.prepareStatement("DELETE FROM jogo_jogador WHERE id_jogo = ?");
        deleteStatement.setInt(1, convocatoriaData.getId());
        deleteStatement.executeUpdate();

        // Buscar o número de cada jogador e inserir na convocatória
        selectStatement = conn.prepareStatement(
            "SELECT CASE WHEN numero = '' OR numero IS NULL THEN 0 ELSE CAST(numero AS UNSIGNED) END AS numero, guarda_redes " +
            "FROM jogador WHERE id = ?"
        );

        insertStatement = conn.prepareStatement(
            "INSERT INTO jogo_jogador (id_jogo, id_jogador, estado, obs, numero, gr) VALUES (?, ?, ?, ?, ?, ?)"
        );

        for (JogadorConvocado jogador : convocatoriaData.getJogadoresConvocatoria()) {
            // Obter o número e o GR da ficha do jogador
            selectStatement.setInt(1, jogador.getId_jogador());
            ResultSet rs = selectStatement.executeQuery();
            int numero = 0;
            boolean guardaRedes = false;
            if (rs.next()) {
                numero = rs.getInt("numero");
                guardaRedes = rs.getBoolean("guarda_redes");
            }
            rs.close();

            // Adicionar ao batch de inserção
            insertStatement.setInt(1, convocatoriaData.getId());
            insertStatement.setInt(2, jogador.getId_jogador());
            insertStatement.setString(3, jogador.getEstado());
            insertStatement.setString(4, jogador.getObs());
            insertStatement.setInt(5, numero);
            // GR do jogo pré-marcado a partir da ficha, só para os convocados
            insertStatement.setBoolean(6, "CONVOCADO".equals(jogador.getEstado()) && guardaRedes);
            insertStatement.addBatch();
        }

        int[] rowsAffected = insertStatement.executeBatch();
        // Indisponibilidades (Z6): repõe as linhas automáticas que o pedido não traz, na mesma transação
        Map<Integer, String> pedido = new HashMap<>();
        for (JogadorConvocado jogador : convocatoriaData.getJogadoresConvocatoria()) {
            pedido.put(jogador.getId_jogador(), jogador.getEstado());
        }
        indisponibilidadeHelper.sincronizaJogo(conn, convocatoriaData.getId(), pedido);
        WahaNotificacaoHelper.Evento eventoWaha = notificaNovosConvocados(conn, convocatoriaData.getId(), convocadosAntes);
        conn.commit();
        if (eventoWaha != null) {
            wahaNotificacaoHelper.agenda(eventoWaha); // D16: so depois do commit
        }

        // Atualizar estado do jogo para INICIADO
        updateEstadoJogo(convocatoriaData.getId(), "INICIADO");

        return rowsAffected.length > 0;

    } catch (SQLException e) {
        if (conn != null) {
            try {
                conn.rollback();
            } catch (SQLException ex) {
                ex.printStackTrace();
            }
        }
        e.printStackTrace();
    } finally {
        try {
            if (deleteStatement != null) deleteStatement.close();
            if (selectStatement != null) selectStatement.close();
            if (insertStatement != null) insertStatement.close();
            if (conn != null) {
                conn.setAutoCommit(true);
                dbUtils.closeConnection(conn);
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }
    return false;
	}

	public ConvocatoriaData getConvocatoriaByJogoId(int jogoId) {

		
		ArrayList<JogadorConvocado> jogadoresConvocados = new ArrayList<JogadorConvocado>();

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement("SELECT id_jogador, nome, jogo_jogador.estado, obs, licença, jogo_jogador.gr, jogador.guarda_redes FROM jogo_jogador inner join jogador on jogo_jogador.id_jogador = jogador.id WHERE id_jogo = ?");

			preparedStatement.setInt(1, jogoId);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {
				JogadorConvocado convocado = new JogadorConvocado(rs.getInt("id_jogador"), rs.getString("nome"), rs.getString("estado"), rs.getString("obs"), rs.getString("licença"));
				convocado.setGr(rs.getBoolean("gr"));
				convocado.setGuarda_redes(rs.getBoolean("guarda_redes"));
				jogadoresConvocados.add(convocado);
			}
			indisponibilidadeHelper.anotaConvocatoria(conn, jogoId, jogadoresConvocados); // Indisponibilidades (Z10)

			return new ConvocatoriaData(jogoId, jogadoresConvocados);

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}

	public boolean updateEstadoJogo(int jogoId, String estado) {

		
		try (Connection conn = dbUtils.getConnection()) {
			System.out.println("JogoHelper | updateEstadoJogo | jogoId: " + jogoId + ", estado: " + estado);
			PreparedStatement preparedStatement = conn.prepareStatement("UPDATE jogo SET estado = ? WHERE id = ?");

			preparedStatement.setString(1, estado);
			preparedStatement.setInt(2, jogoId);

			int rowsAffected = preparedStatement.executeUpdate();
			return rowsAffected > 0;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return false;
	}	

	public ArrayList<JogoData> getJogosByJogadorId(int jogadorId) {
		
		ArrayList<JogoData> jogos = new ArrayList<>();

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement("SELECT j.id, j.epoca_id, j.equipa_id, j.tipoequipa, j.data, j.hora, j.local, j.golos_equipa, j.equipa_adv_id, clube.nome AS clube_nome, j.tipoequipa_adv, j.golos_equipa_adv, j.tipo_local, j.competicao_id, competicao_descritivo AS competicao_nome, j.arbitro_1, j.arbitro_2, j.estado, j.hora_concentracao, j.obs, j.numerojogo, jj.*, jg.nome AS jogador_nome, jg.licença " +
										"FROM jogo_jogador jj " +
										"INNER JOIN jogo j ON jj.id_jogo = j.id " +
										"INNER JOIN jogador jg ON jg.id = jj.id_jogador " +
										"INNER JOIN clube ON clube.id = j.equipa_adv_id " +
										"WHERE jj.id_jogador = ? and jj.estado<>'INDISPONÍVEL'" +
										"ORDER BY j.data, j.hora");

			preparedStatement.setInt(1, jogadorId);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				JogoData jogo = new JogoData(rs.getInt("id"), rs.getInt("epoca_id"), rs.getInt("equipa_id"),
						rs.getString("tipoequipa"), rs.getString("data"), rs.getString("hora"), rs.getString("local"),
						rs.getInt("golos_equipa"), rs.getInt("equipa_adv_id"), rs.getString("tipoequipa_adv"),
						rs.getString("clube_nome"), rs.getInt("golos_equipa_adv"), rs.getString("tipo_local"), rs.getInt("competicao_id"),
						rs.getString("competicao_nome"), rs.getString("arbitro_1"), rs.getString("arbitro_2"), rs.getString("estado"),
						rs.getString("hora_concentracao"), rs.getString("obs"), rs.getString("numerojogo"));

				JogadorJogo jogadorNoJogo = new JogadorJogo(rs.getInt("id_jogador"), rs.getString("jogador_nome"), rs.getBoolean("capitao"), rs.getInt("numero"),
						rs.getInt("amarelo"), rs.getInt("azul"), rs.getInt("vermelho"), rs.getInt("golo_p"),
						rs.getInt("golo_ld"), rs.getInt("golo_pp"), rs.getInt("golo_up"), rs.getInt("golo_normal"),
						rs.getInt("golo_s_p"), rs.getInt("golo_s_ld"), rs.getInt("golo_s_up"), rs.getInt("golo_s_pp"),
						rs.getInt("golo_s_normal"), rs.getString("estado"), rs.getString("obs"), rs.getInt("faltas"), rs.getInt("assistencias"),
						rs.getInt("recuperacoes_bola"), rs.getInt("perdas_bola"), rs.getInt("remates"), rs.getInt("penalty_falhado"), rs.getInt("penalty_defesa"),
						rs.getInt("ld_falhado"), rs.getInt("ld_defesa"), rs.getString("Licença"), rs.getBoolean("gr"));

				jogadorNoJogo.setTitular(rs.getBoolean("titular"));
				jogadorNoJogo.setEmCampo(rs.getBoolean("em_campo"));
				jogadorNoJogo.setTempoJogoSegundos(rs.getInt("tempo_jogo_segundos"));
				Object excluidoAte = rs.getObject("excluido_ate_segundos");
				jogadorNoJogo.setExcluidoAteSegundos(excluidoAte != null ? rs.getInt("excluido_ate_segundos") : null);

				ArrayList<JogadorJogo> jogadores = new ArrayList<>();
				jogadores.add(jogadorNoJogo);
				jogo.setJogadores(jogadores);

				jogos.add(jogo);
			}

			return jogos;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		} 
		return null;
	}
}

