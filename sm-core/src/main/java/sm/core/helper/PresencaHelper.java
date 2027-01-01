package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import sm.core.data.PresencaData;
import sm.core.data.PresencaJogadorData;
import sm.core.data.PresencaJogadorFisicoData;
import sm.core.security.PedidoInvalidoException;
import sm.core.utils.EmailService;
import sm.core.utils.TenantProperties;

@Component
public class PresencaHelper {

	private static final Logger log = LoggerFactory.getLogger(PresencaHelper.class);

	@Autowired
	private EmailService emailService;

	@Autowired
	private TenantProperties tenantProperties;

	@Autowired
	private PerformanceHelper performanceHelper;

	private final DBUtils dbUtils;

	public PresencaHelper(DBUtils dbUtils) {
		this.dbUtils = dbUtils;
	}

	public ArrayList<PresencaData> loadPresencasbyData(int DataInicio, int DataFim, int equipaID) {

		PresencaData presencaData = null;
		ArrayList<PresencaData> presencas = new ArrayList<PresencaData>();
		Connection conn = null;

		try {
			// PreparedStatement preparedStatement =
			// dbUtils.getConnection().prepareStatement("select\r\n" + " *\r\n"
			// + " from PRESENCAS P\r\n" + "inner join presenca_jogador pj on\r\n" + "
			// pj.id_presenca = p.id\r\n"
			// + "inner join escalao_epoca ee on\r\n" + " ee.id = p.id_equipa\r\n"
			// + "inner join utilizadores u on\r\n" + " u.id = p.utilizador_criacao\r\n"
			// + "inner join jogador j on\r\n" + " j.id = pj.id_jogador\r\n" + "where\r\n" +
			// " ee.id =?\r\n"
			// + " and \r\n" + " ((?=1 and ?=1) or \r\n" + " p.`data` between ? and ?)\r\n"
			// + "order by\r\n"
			// + " p.data,\r\n" + " p.hora,\r\n" + " p.id ");

			conn = dbUtils.getConnection();
			PreparedStatement preparedStatement = conn.prepareStatement("select * FROM(\r\n"
					+ "select p.id, p.data, p.hora, p.id_equipa , ee.nome as nomeequipa, p.datacriacao , p.utilizador_criacao , u.nome as nomeutilizador, pj.id_jogador as id_item, j.nome, pj.estado, pj.motivo, pj.classificacao, j.guarda_redes as gr, 'J' as tipo\r\n"
					+ "from presencas p inner join presenca_jogador pj on pj.id_presenca = p.id\r\n"
					+ "inner join escalao_epoca ee on 	ee.id = p.id_equipa\r\n"
					+ "inner join utilizadores u on 	u.id = p.utilizador_criacao\r\n"
					+ "inner join jogador j on j.id = pj.id_jogador where 	ee.id =?\r\n"
					+ "and  ((?=1 and ?=1) or  p.`data` between ? and ?) \r\n" + "union\r\n"
					+ "select  p.id, p.data, p.hora, p.id_equipa , ee.nome as nomeequipa, p.datacriacao , p.utilizador_criacao , u.nome as nomeutilizador, ps.id_staff  as id_item, j.nome, ps.estado, ps.motivo, null as classificacao, 0 as gr, 'S' as tipo \r\n"
					+ "from presencas p inner join presenca_staff ps on ps.id_presenca = p.id\r\n"
					+ "inner join escalao_epoca ee on 	ee.id = p.id_equipa\r\n"
					+ "inner join utilizadores u on 	u.id = p.utilizador_criacao\r\n"
					+ "inner join staff j on j.id = ps.id_staff where 	ee.id =? and j.id_jogador=0\r\n"
					+ "and  ((?=1 and ?=1) or  p.`data` between ? and ?) \r\n" + "union\r\n"
					+ "select  p.id, p.data, p.hora, p.id_equipa , ee.nome as nomeequipa, p.datacriacao , p.utilizador_criacao , u.nome as nomeutilizador, ps.id_staff  as id_item, j.nome, ps.estado, ps.motivo, null as classificacao, 0 as gr, 'S' as tipo \r\n"
					+ "from presencas p inner join presenca_staff ps on ps.id_presenca = p.id\r\n"
					+ "inner join escalao_epoca ee on 	ee.id = p.id_equipa\r\n"
					+ "inner join utilizadores u on 	u.id = p.utilizador_criacao\r\n"
					+ "inner join staff s on s.id = ps.id_staff \r\n"
					+ "inner join jogador j on j.id = s.id_jogador where 	ee.id =? and s.id_jogador<>0\r\n"
					+ "and  ((?=1 and ?=1) or  p.`data` between ? and ?) \r\n" + ") A \r\n"
					+ "order by data, hora, id, tipo");

			preparedStatement.setInt(1, equipaID);
			preparedStatement.setInt(2, DataInicio);
			preparedStatement.setInt(3, DataFim);
			preparedStatement.setInt(4, DataInicio);
			preparedStatement.setInt(5, DataFim);

			preparedStatement.setInt(6, equipaID);
			preparedStatement.setInt(7, DataInicio);
			preparedStatement.setInt(8, DataFim);
			preparedStatement.setInt(9, DataInicio);
			preparedStatement.setInt(10, DataFim);

			preparedStatement.setInt(11, equipaID);
			preparedStatement.setInt(12, DataInicio);
			preparedStatement.setInt(13, DataFim);
			preparedStatement.setInt(14, DataInicio);
			preparedStatement.setInt(15, DataFim);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {
				if (presencaData == null) {
					presencaData = new PresencaData(rs.getInt("id"), rs.getInt("data"), rs.getString("hora"),
							rs.getInt("id_equipa"), rs.getString("nomeequipa"), rs.getString("datacriacao"),
							rs.getInt("utilizador_criacao"), rs.getString("nomeutilizador"));

				} else {
					if (presencaData.getId() != rs.getInt("id")) {
						presencas.add(presencaData);
						presencaData = new PresencaData(rs.getInt("id"), rs.getInt("data"), rs.getString("hora"),
								rs.getInt("id_equipa"), rs.getString("nomeequipa"), rs.getString("datacriacao"),
								rs.getInt("utilizador_criacao"), rs.getString("nomeutilizador"));

					}

				}

				if (rs.getString("tipo").equals("J")) {
					int classificacao = rs.getInt("classificacao");
					Integer classificacaoObj = rs.wasNull() ? null : classificacao;
					presencaData.addJogador(rs.getInt("id_item"), rs.getString("nome"), rs.getString("estado"),
							rs.getString("motivo"), classificacaoObj).setGr(rs.getBoolean("gr"));
				}

				if (rs.getString("tipo").equals("S")) {
					presencaData.addStaff(rs.getInt("id_item"), rs.getString("nome"), rs.getString("estado"),
							rs.getString("motivo"));
				}

			}

			presencas.add(presencaData);
			juntaFisicos(conn, presencas);

			dbUtils.closeConnection(conn);
			return presencas;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			if (conn != null) {
				try {
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
		}

		return null;
	}

	/**
	 * presencas-outros-escaloes (B1): presencas de outras equipas da mesma epoca, so com os atletas do plantel da
	 * equipa indicada. Nas equipas que nao sao do utilizador o motivo (jogador e fisico) vai vazio; sem staff,
	 * autor nem classificacao. parmIdUtilizador null = ADMIN (todas as equipas sao "suas").
	 */
	public ArrayList<PresencaData> loadPresencasOutrosEscaloes(int parmDataInicio, int parmDataFim, int parmIdEquipa,
			int parmTenantId, Integer parmIdUtilizador) {
		ArrayList<PresencaData> presencas = new ArrayList<>();
		Set<Integer> naoProprias = new HashSet<>();
		int admin = parmIdUtilizador == null ? 1 : 0;
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement ps = conn.prepareStatement("select p.id, p.data, p.hora, p.id_equipa, ee.nome as nomeequipa, "
					+ "pj.id_jogador, j.nome, j.guarda_redes, pj.estado, "
					+ "case when (? = 1 or ue.id_escalao_epoca is not null) then coalesce(pj.motivo, '') else '' end as motivo, "
					+ "(? = 1 or ue.id_escalao_epoca is not null) as propria "
					+ "from escalao_epoca ea "
					+ "inner join epoca e on e.id = ea.id_epoca and e.tenant_id = ? "
					+ "inner join escalao_epoca ee on ee.id_epoca = ea.id_epoca and ee.id <> ea.id "
					+ "inner join presencas p on p.id_equipa = ee.id "
					+ "inner join presenca_jogador pj on pj.id_presenca = p.id "
					+ "inner join jogador j on j.id = pj.id_jogador "
					+ "left join (select distinct id_escalao_epoca from utilizadores_escalao where id_utilizador = ?) ue "
					+ "on ue.id_escalao_epoca = p.id_equipa "
					+ "where ea.id = ? "
					+ "and pj.id_jogador in (select eej.id_jogador from escalao_epoca_jogador eej where eej.id_escalao_epoca = ea.id) "
					+ "and ((? = 1 and ? = 1) or p.`data` between ? and ?) "
					+ "order by p.data, p.hora, p.id");
			ps.setInt(1, admin);
			ps.setInt(2, admin);
			ps.setInt(3, parmTenantId);
			ps.setInt(4, parmIdUtilizador == null ? -1 : parmIdUtilizador);
			ps.setInt(5, parmIdEquipa);
			ps.setInt(6, parmDataInicio);
			ps.setInt(7, parmDataFim);
			ps.setInt(8, parmDataInicio);
			ps.setInt(9, parmDataFim);
			ResultSet rs = ps.executeQuery();
			PresencaData presencaData = null;
			while (rs.next()) {
				if (presencaData == null || presencaData.getId() != rs.getInt("id")) {
					presencaData = new PresencaData(rs.getInt("id"), rs.getInt("data"), rs.getString("hora"),
							rs.getInt("id_equipa"), rs.getString("nomeequipa"), null, 0, null);
					presencas.add(presencaData);
					if (!rs.getBoolean("propria")) {
						naoProprias.add(presencaData.getId());
					}
				}
				presencaData.addJogador(rs.getInt("id_jogador"), rs.getString("nome"), rs.getString("estado"),
						rs.getString("motivo"), null).setGr(rs.getBoolean("guarda_redes"));
			}
			juntaFisicos(conn, presencas);
			for (PresencaData p : presencas) {
				if (naoProprias.contains(p.getId())) {
					for (PresencaJogadorData j : p.getJogadoresPresenca()) {
						for (PresencaJogadorFisicoData f : j.getFisicos()) {
							f.setMotivo("");
						}
					}
				}
			}
			return presencas;
		} catch (SQLException e) {
			log.error("PresencaHelper | loadPresencasOutrosEscaloes | idEquipa:{} | Erro: {}", parmIdEquipa, e.getMessage());
			throw new IllegalStateException("Erro ao carregar presenças noutros escalões", e);
		}
	}

	public PresencaData loadPresencasbyID(int id) {

		PresencaData presencaData = null;
		Connection conn = null;

		try {
			conn = dbUtils.getConnection();
			PreparedStatement preparedStatement = conn
					.prepareStatement("select\r\n" + "	p.id,\r\n" + "	data,\r\n" + "	hora,\r\n" + "	id_equipa,\r\n"
							+ "	ee.nome,\r\n" + "	datacriacao,\r\n" + "	utilizador_criacao,\r\n" + "	u.nome,\r\n"
							+ "	pj.id_jogador,\r\n" + "	j.nome,\r\n" + "	pj.estado,\r\n" + "	pj.motivo,\r\n"
							+ "	pj.classificacao,\r\n" + "	j.guarda_redes\r\n"
							+ "from\r\n" + "	presencas p\r\n" + "inner join presenca_jogador pj on\r\n"
							+ "	pj.id_presenca = p.id\r\n" + "inner join escalao_epoca ee on\r\n"
							+ "	ee.id = p.id_equipa\r\n" + "inner join utilizadores u on\r\n"
							+ "	u.id = p.utilizador_criacao\r\n" + "inner join jogador j on\r\n"
							+ "	j.id = pj.id_jogador\r\n" + "where\r\n" + "	p.id = ? order by p.id");

			preparedStatement.setInt(1, id);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}
			presencaData = null;
			while (rs.next()) {
				if (presencaData == null) {
					presencaData = new PresencaData(rs.getInt("id"), rs.getInt("data"), rs.getString("hora"),
							rs.getInt("id_equipa"), rs.getString("ee.nome"), rs.getString("datacriacao"),
							rs.getInt("utilizador_criacao"), rs.getString("u.nome"));

				}

				int classificacao = rs.getInt("pj.classificacao");
				Integer classificacaoObj = rs.wasNull() ? null : classificacao;
				presencaData.addJogador(rs.getInt("pj.id_jogador"), rs.getString("j.nome"), rs.getString("pj.estado"),
						rs.getString("pj.motivo"), classificacaoObj).setGr(rs.getBoolean("j.guarda_redes"));
			}

			preparedStatement = conn
					.prepareStatement("select ps.id_staff, s.nome, ps.estado, ps.motivo\r\n" + "from presencas p\r\n"
							+ "inner join presenca_staff ps on ps.id_presenca = p.id\r\n"
							+ "inner join escalao_epoca ee on ee.id = p.id_equipa\r\n"
							+ "inner join utilizadores u on u.id = p.utilizador_criacao\r\n"
							+ "inner join staff s on s.id = ps.id_staff \r\n" + "where p.id = ? and s.id_jogador =0\r\n"
							+ "union\r\n" + "select ps.id_staff, j.nome, ps.estado, ps.motivo\r\n"
							+ "from presencas p\r\n" + "inner join presenca_staff ps on ps.id_presenca = p.id\r\n"
							+ "inner join escalao_epoca ee on ee.id = p.id_equipa\r\n"
							+ "inner join utilizadores u on u.id = p.utilizador_criacao\r\n"
							+ "inner join staff s on s.id = ps.id_staff \r\n"
							+ "inner join jogador j on s.id_jogador =j.id \r\n"
							+ "where p.id = ? and s.id_jogador <>0");

			preparedStatement.setInt(1, id);
			preparedStatement.setInt(2, id);

			rs = preparedStatement.executeQuery();

			while (rs.next()) {
				presencaData.addStaff(rs.getInt(1), rs.getString(2), rs.getString(3), rs.getString(4));
			}
			juntaFisicos(conn, java.util.Collections.singletonList(presencaData));

			dbUtils.closeConnection(conn);
			return presencaData;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			if (conn != null) {
				try {
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
		}

		return null;
	}

	public boolean isPresencasbyEquipaDataHora(int idEquipa, int Data, String Hora) {

		PresencaData presencaData = null;
		Connection conn = null;

		try {
			conn = dbUtils.getConnection();
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select *from presencas p inner join presenca_jogador pj on pj.id_presenca =p.id \r\n"
							+ "inner join escalao_epoca ee on ee.id =p.id_equipa \r\n"
							+ "inner join utilizadores u on u.id=p.utilizador_criacao \r\n"
							+ "inner join jogador j on j.id=pj.id_jogador where id_equipa=? and data=? and hora=?\r\n"
							+ " ");

			preparedStatement.setInt(1, idEquipa);
			preparedStatement.setInt(2, Data);
			preparedStatement.setString(3, Hora);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return false;
			}

			while (rs.next()) {

				presencaData = new PresencaData(rs.getInt("id"), rs.getInt("data"), rs.getString("hora"),
						rs.getInt("id_equipa"), rs.getString("ee.nome"), rs.getString("datacriacao"),
						rs.getInt("utilizador_criacao"), rs.getString("u.nome"));

			}

			dbUtils.closeConnection(conn);
			if (presencaData != null) {
				return true;
			} else {
				return false;
			}

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			if (conn != null) {
				try {
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
		}

		return false;
	}

	public int totalTrainings(int parmEquipaID) {

		int numTreinos = 0;
		Connection conn = null;

		try {
			conn = dbUtils.getConnection();
			PreparedStatement preparedStatement = conn
					.prepareStatement("select count(*) from presencas where id_equipa =?");

			preparedStatement.setInt(1, parmEquipaID);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return 0;
			}
			while (rs.next()) {
				numTreinos = rs.getInt(1);
			}

			dbUtils.closeConnection(conn);

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			if (conn != null) {
				try {
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
		}

		return numTreinos;
	}

	public int totalAthletesByEstado(int parmEquipaID, String parmEstado) {

		int numTotalAthletesPresent = 0;
		Connection conn = null;

		try {
			conn = dbUtils.getConnection();
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select count(*) from presenca_jogador p inner join presencas on presencas.id=id_presenca where estado=? and id_equipa=?");

			preparedStatement.setString(1, parmEstado);
			preparedStatement.setInt(2, parmEquipaID);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return 0;
			}
			while (rs.next()) {
				numTotalAthletesPresent = rs.getInt(1);
			}

			dbUtils.closeConnection(conn);

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			if (conn != null) {
				try {
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
		}

		return numTotalAthletesPresent;
	}

	public ArrayList<String> loadHistoricoByID(int id) {

		Connection conn = null;
		try {
			conn = dbUtils.getConnection();
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select concat( ph.`data`, '  ',  u.nome, '   ', ph.alteracao) as hist from presencas_historico ph \r\n"
							+ "inner join utilizadores u on u.id=ph.id_utilizador \r\n" + "where ph.id_presenca =? ");

			preparedStatement.setInt(1, id);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			ArrayList<String> historico = new ArrayList<String>();
			String historicoItem = "";

			while (rs.next()) {
				historicoItem = rs.getString("hist");
				historico.add(historicoItem);
			}

			dbUtils.closeConnection(conn);
			return historico;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
			if (conn != null) {
				try {
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
		}

		return null;
	}

	public boolean createPresenca(PresencaData parmPresencaData, String parmTenantId) {

		Connection conn = null;
		try {
			conn = dbUtils.getConnection();
			inserePresenca(conn, parmPresencaData);

			// Indisponibilidades (Z15, R21): o email omite o motivo dos jogadores indisponiveis nessa data
			java.util.List<Integer> idsJogadores = new java.util.ArrayList<>();
			for (PresencaJogadorData jogador : parmPresencaData.getJogadoresPresenca()) {
				idsJogadores.add(jogador.getId_jogador());
			}
			java.util.Set<Integer> semMotivo = IndisponibilidadeHelper.comIndisponibilidade(conn, idsJogadores,
					parmPresencaData.getData());

			dbUtils.closeConnection(conn);
			conn = null; // to avoid closing again in catch

			// enviar email de registo presenca
			sendEmailPresencaRegisto(parmPresencaData, parmTenantId, false, semMotivo);

			return true;

		} catch (SQLException e) {
			if (conn != null) {
				try {
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
			return false;
		}

	}

	/**
	 * Insere a presença (cabeçalho, jogadores e staff) na ligação indicada, sem
	 * commit nem email. Usado por createPresenca (autocommit) e pelo Micro Ciclo
	 * (em transação, D19).
	 *
	 * @return o id da presença criada
	 */
	public int inserePresenca(Connection conn, PresencaData parmPresencaData) throws SQLException {

		// Configuração de performance: se a equipa não permite o registo de
		// classificações, as classificações recebidas são ignoradas.
		if (!performanceHelper.permiteRegistoClassificacao(parmPresencaData.getId_escalao())) {
			limparClassificacoes(parmPresencaData);
		}

		{
			PreparedStatement preparedStatement = conn.prepareStatement(
					"insert into presencas(data, hora, id_equipa, datacriacao, utilizador_criacao)\r\n"
							+ "values (?, ?, ?, NOW(), ?)",
					PreparedStatement.RETURN_GENERATED_KEYS);

			preparedStatement.setInt(1, parmPresencaData.getData());
			preparedStatement.setString(2, parmPresencaData.getHora());
			preparedStatement.setInt(3, parmPresencaData.getId_escalao());
			preparedStatement.setInt(4, parmPresencaData.getId_utilizador_criacao());
			preparedStatement.executeUpdate();

			ResultSet rs = preparedStatement.getGeneratedKeys();
			if (rs.next()) {
				parmPresencaData.setId(rs.getInt(1));

			}

			for (int i = 0; i < parmPresencaData.getJogadoresPresenca().size(); i++) {

				preparedStatement = conn
						.prepareStatement("insert into presenca_jogador(id_presenca, id_jogador, estado, motivo, classificacao) VALUES(?, ?, ?, ?, ?)");

				preparedStatement.setInt(1, parmPresencaData.getId());
				preparedStatement.setInt(2, parmPresencaData.getJogadoresPresenca().get(i).getId_jogador());
				preparedStatement.setString(3, parmPresencaData.getJogadoresPresenca().get(i).getEstado());
				preparedStatement.setString(4, parmPresencaData.getJogadoresPresenca().get(i).getMotivo());
				Integer classificacao = parmPresencaData.getJogadoresPresenca().get(i).getClassificacao();
				if (classificacao == null) {
					preparedStatement.setNull(5, java.sql.Types.TINYINT);
				} else {
					preparedStatement.setInt(5, classificacao);
				}
				preparedStatement.executeUpdate();

			}

			for (int i = 0; i < parmPresencaData.getStaffPresenca().size(); i++) {

				preparedStatement = conn
						.prepareStatement("insert into presenca_staff VALUES(?, ?, ?, ?)");

				preparedStatement.setInt(1, parmPresencaData.getId());
				preparedStatement.setInt(2, parmPresencaData.getStaffPresenca().get(i).getid_staff());
				preparedStatement.setString(3, parmPresencaData.getStaffPresenca().get(i).getEstado());
				preparedStatement.setString(4, parmPresencaData.getStaffPresenca().get(i).getMotivo());
				preparedStatement.executeUpdate();

			}

			return parmPresencaData.getId();
		}

	}

	/**
	 * Remove as classificações de desempenho dos jogadores da presença.
	 * Utilizado quando a configuração da equipa não permite o registo de
	 * classificações (performance_config.permitir_registo = 0).
	 */
	private static void limparClassificacoes(PresencaData parmPresencaData) {
		if (parmPresencaData.getJogadoresPresenca() == null) {
			return;
		}
		for (PresencaJogadorData jogador : parmPresencaData.getJogadoresPresenca()) {
			jogador.setClassificacao(null);
		}
	}

	/** Q10: quem nao tem VER_PERFORMANCE nao regista classificacoes (limpa quando o primeiro parametro e false). */
	public static void limpaClassificacoes(boolean parmPodeClassificar, PresencaData parmPresencaData) {
		if (!parmPodeClassificar) {
			limparClassificacoes(parmPresencaData);
		}
	}

	/**
	 * @param parmMantemClassificacoes quem nao tem VER_PERFORMANCE (Q10): cada jogador fica com a
	 *                                 classificacao gravada (os jogadores novos ficam sem classificacao)
	 */
	public boolean updatePresenca(PresencaData parmPresencaData, Integer parmIdUtilizador,
			boolean parmMantemClassificacoes, List<Map<String, Object>> parmFisicos) {

		PresencaData oldPresenca = loadPresencasbyID(parmPresencaData.getId());
		if (parmMantemClassificacoes && parmPresencaData.getJogadoresPresenca() != null) {
			for (PresencaJogadorData jogador : parmPresencaData.getJogadoresPresenca()) {
				Integer gravada = null;
				if (oldPresenca != null && oldPresenca.getJogadoresPresenca() != null) {
					for (PresencaJogadorData antigo : oldPresenca.getJogadoresPresenca()) {
						if (antigo.getId_jogador() == jogador.getId_jogador()) {
							gravada = antigo.getClassificacao();
						}
					}
				}
				jogador.setClassificacao(gravada);
			}
		}
		// D-H: depois de repor as gravadas. Configuração de performance: se a equipa não
		// permite o registo de classificações, as classificações recebidas são ignoradas.
		if (!performanceHelper.permiteRegistoClassificacao(parmPresencaData.getId_escalao())) {
			limparClassificacoes(parmPresencaData);
		}
		Connection conn = null;

		try {
			// presenca-fisico: tudo numa transacao (historico incluido), validado antes de escrever
			conn = dbUtils.getConnection();
			conn.setAutoCommit(false);
			Map<String, String[]> fisicosGravados = leFisicosGravados(conn, parmPresencaData.getId());
			validaFisicos(parmPresencaData.getJogadoresPresenca(), parmFisicos, fisicosGravados);

			// compara se o dia e/ou hora foram alterados:
			if (oldPresenca.getData() != parmPresencaData.getData()) {
				registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
						"Alteração da Data | " + oldPresenca.getData() + " => " + parmPresencaData.getData());
			}
			if (!oldPresenca.getHora().trim().equals(parmPresencaData.getHora().trim())) {
				// regista alteração da hora
				registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
						"Alteração da Hora | " + oldPresenca.getHora() + " => " + parmPresencaData.getHora());
			}

			for (int i = 0; i < oldPresenca.getJogadoresPresenca().size(); i++) {

				for (int z = 0; z < parmPresencaData.getJogadoresPresenca().size(); z++) {
					if (oldPresenca.getJogadoresPresenca().get(i).getId_jogador() == parmPresencaData
							.getJogadoresPresenca().get(z).getId_jogador()) {
						// compara o estado
						if (!oldPresenca.getJogadoresPresenca().get(i).getEstado()
								.equals(parmPresencaData.getJogadoresPresenca().get(z).getEstado())) {
							// regista alteração de estado
							registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
									"Alteração do estado do Jogador | "
											+ parmPresencaData.getJogadoresPresenca().get(z).getNome_jogador() + ": "
											+ oldPresenca.getJogadoresPresenca().get(i).getEstado() + " => "
											+ parmPresencaData.getJogadoresPresenca().get(z).getEstado());
						}
						if (!oldPresenca.getJogadoresPresenca().get(i).getMotivo()
								.equals(parmPresencaData.getJogadoresPresenca().get(z).getMotivo())) {
							// regista alteração de motivo
							registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
									"Alteração do motivo do Jogador | "
											+ parmPresencaData.getJogadoresPresenca().get(z).getNome_jogador() + ": "
											+ oldPresenca.getJogadoresPresenca().get(i).getMotivo() + " => "
											+ parmPresencaData.getJogadoresPresenca().get(z).getMotivo());

						}
					}
				}

			}

			// STAFF

			for (int i = 0; i < oldPresenca.getStaffPresenca().size(); i++) {

				for (int z = 0; z < parmPresencaData.getStaffPresenca().size(); z++) {
					if (oldPresenca.getStaffPresenca().get(i).getid_staff() == parmPresencaData.getStaffPresenca()
							.get(z).getid_staff()) {
						// compara o estado
						if (!oldPresenca.getStaffPresenca().get(i).getEstado()
								.equals(parmPresencaData.getStaffPresenca().get(z).getEstado())) {
							// regista alteração de estado
							registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
									"Alteração do estado do Staff | "
											+ parmPresencaData.getStaffPresenca().get(z).getnome_staff() + ": "
											+ oldPresenca.getStaffPresenca().get(i).getEstado() + " => "
											+ parmPresencaData.getStaffPresenca().get(z).getEstado());
						}
						if (!oldPresenca.getStaffPresenca().get(i).getMotivo()
								.equals(parmPresencaData.getStaffPresenca().get(z).getMotivo())) {
							// regista alteração de motivo
							registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
									"Alteração do motivo do Staff | "
											+ parmPresencaData.getStaffPresenca().get(z).getnome_staff() + ": "
											+ oldPresenca.getStaffPresenca().get(i).getMotivo() + " => "
											+ parmPresencaData.getStaffPresenca().get(z).getMotivo());

						}
					}
				}

			}

			for (int i = oldPresenca.getJogadoresPresenca().size(); i < parmPresencaData.getJogadoresPresenca()
					.size(); i++) {

				// significa que é um jogador novo na ficha. Registar no histórico
				registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
						"Novo Jogador:" + parmPresencaData.getJogadoresPresenca().get(i).getNome_jogador()
								+ " | Estado:" + parmPresencaData.getJogadoresPresenca().get(i).getEstado() + " Motivo:"
								+ parmPresencaData.getJogadoresPresenca().get(i).getMotivo());

				// insere novo jogador na presenca

				PreparedStatement preparedStatement = conn.prepareStatement(
						"insert into  presenca_jogador(id_presenca, id_jogador, estado, motivo, classificacao) VALUES(?,?,?,?,?)");

				preparedStatement.setString(3, parmPresencaData.getJogadoresPresenca().get(i).getEstado());
				preparedStatement.setString(4, parmPresencaData.getJogadoresPresenca().get(i).getMotivo());
				preparedStatement.setInt(1, parmPresencaData.getId());
				preparedStatement.setInt(2, parmPresencaData.getJogadoresPresenca().get(i).getId_jogador());
				Integer classificacaoNovo = parmPresencaData.getJogadoresPresenca().get(i).getClassificacao();
				if (classificacaoNovo == null) {
					preparedStatement.setNull(5, java.sql.Types.TINYINT);
				} else {
					preparedStatement.setInt(5, classificacaoNovo);
				}
				preparedStatement.executeUpdate();

			}


			PreparedStatement preparedStatement = conn
					.prepareStatement("update presencas set data=?, hora=?\r\n" + "where id=?");

			preparedStatement.setInt(1, parmPresencaData.getData());
			preparedStatement.setString(2, parmPresencaData.getHora());
			preparedStatement.setInt(3, parmPresencaData.getId());
			preparedStatement.executeUpdate();

			for (int i = 0; i < parmPresencaData.getJogadoresPresenca().size(); i++) {

				preparedStatement = conn.prepareStatement(
						"update presenca_jogador set estado=?, motivo=?, classificacao=? where id_presenca=? and id_jogador=?");

				preparedStatement.setString(1, parmPresencaData.getJogadoresPresenca().get(i).getEstado());
				preparedStatement.setString(2, parmPresencaData.getJogadoresPresenca().get(i).getMotivo());
				Integer classificacaoUpdate = parmPresencaData.getJogadoresPresenca().get(i).getClassificacao();
				if (classificacaoUpdate == null) {
					preparedStatement.setNull(3, java.sql.Types.TINYINT);
				} else {
					preparedStatement.setInt(3, classificacaoUpdate);
				}
				preparedStatement.setInt(4, parmPresencaData.getId());
				preparedStatement.setInt(5, parmPresencaData.getJogadoresPresenca().get(i).getId_jogador());
				preparedStatement.executeUpdate();

			}

			for (int i = 0; i < parmPresencaData.getStaffPresenca().size(); i++) {

				preparedStatement = conn.prepareStatement(
						"update presenca_staff set estado=?, motivo=? where id_presenca=? and id_staff=?");

				preparedStatement.setString(1, parmPresencaData.getStaffPresenca().get(i).getEstado());
				preparedStatement.setString(2, parmPresencaData.getStaffPresenca().get(i).getMotivo());
				preparedStatement.setInt(3, parmPresencaData.getId());
				preparedStatement.setInt(4, parmPresencaData.getStaffPresenca().get(i).getid_staff());
				preparedStatement.executeUpdate();

			}

			for (int i = oldPresenca.getStaffPresenca().size(); i < parmPresencaData.getStaffPresenca()
					.size(); i++) {

				// significa que é um staff novo na ficha. Registar no histórico
				registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
						"Novo Staff:" + parmPresencaData.getStaffPresenca().get(i).getnome_staff()
								+ " | Estado:" + parmPresencaData.getStaffPresenca().get(i).getEstado() + " Motivo:"
								+ parmPresencaData.getStaffPresenca().get(i).getMotivo());

				// insere novo staff na presenca

				preparedStatement = conn.prepareStatement(
						"insert into  presenca_staff(id_presenca, id_staff, estado, motivo) VALUES(?,?,?,?)");

				preparedStatement.setInt(1, parmPresencaData.getId());
				preparedStatement.setInt(2, parmPresencaData.getStaffPresenca().get(i).getid_staff());
				preparedStatement.setString(3, parmPresencaData.getStaffPresenca().get(i).getEstado());
				preparedStatement.setString(4, parmPresencaData.getStaffPresenca().get(i).getMotivo());
				preparedStatement.executeUpdate();

			}

			// Delete removed players
			for (int i = 0; i < oldPresenca.getJogadoresPresenca().size(); i++) {
				boolean found = false;
				for (int z = 0; z < parmPresencaData.getJogadoresPresenca().size(); z++) {
					if (oldPresenca.getJogadoresPresenca().get(i).getId_jogador() == parmPresencaData
							.getJogadoresPresenca().get(z).getId_jogador()) {
						found = true;
						break;
					}
				}
				if (!found) {
					// Delete from DB
					preparedStatement = conn.prepareStatement(
							"delete from presenca_fisico where id_presenca=? and id_jogador=?");
					preparedStatement.setInt(1, parmPresencaData.getId());
					preparedStatement.setInt(2, oldPresenca.getJogadoresPresenca().get(i).getId_jogador());
					preparedStatement.executeUpdate();
					preparedStatement = conn.prepareStatement(
							"delete from presenca_jogador where id_presenca=? and id_jogador=?");
					preparedStatement.setInt(1, parmPresencaData.getId());
					preparedStatement.setInt(2, oldPresenca.getJogadoresPresenca().get(i).getId_jogador());
					preparedStatement.executeUpdate();
					// Log in history
					registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
							"Jogador removido: " + oldPresenca.getJogadoresPresenca().get(i).getNome_jogador());
				}
			}

			// Delete removed staff
			for (int i = 0; i < oldPresenca.getStaffPresenca().size(); i++) {
				boolean found = false;
				for (int z = 0; z < parmPresencaData.getStaffPresenca().size(); z++) {
					if (oldPresenca.getStaffPresenca().get(i).getid_staff() == parmPresencaData.getStaffPresenca()
							.get(z).getid_staff()) {
						found = true;
						break;
					}
				}
				if (!found) {
					// Delete from DB
					preparedStatement = conn.prepareStatement(
							"delete from presenca_staff where id_presenca=? and id_staff=?");
					preparedStatement.setInt(1, parmPresencaData.getId());
					preparedStatement.setInt(2, oldPresenca.getStaffPresenca().get(i).getid_staff());
					preparedStatement.executeUpdate();
					// Log in history
					registaHistorico(conn, parmPresencaData.getId(), parmIdUtilizador,
							"Staff removido: " + oldPresenca.getStaffPresenca().get(i).getnome_staff());
				}
			}

			gravaFisicos(conn, parmPresencaData.getId(), parmPresencaData.getJogadoresPresenca(), fisicosGravados,
					parmIdUtilizador, rotulosFisicos(parmFisicos));

			conn.commit();
			return true;

		} catch (SQLException | RuntimeException e) {
			if (conn != null) {
				try {
					conn.rollback();
				} catch (Exception ex) {
					// ignore
				}
			}
			if (e instanceof RuntimeException) {
				throw (RuntimeException) e; // 400 da validacao dos fisicos
			}
			e.printStackTrace();
			return false;
		} finally {
			if (conn != null) {
				try {
					conn.setAutoCommit(true);
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
		}

	}

	/** presenca-fisico: estados aceites num fisico. */
	static final Set<String> ESTADOS_FISICO = Set.of("Presente", "Ausente (Avisou)", "Ausente (Não Avisou)", "Lesão");

	private static String chaveFisico(int parmIdJogador, int parmIdFisico) {
		return parmIdJogador + "_" + parmIdFisico;
	}

	/** Estados de fisico gravados, por idJogador_idFisico -> {estado, motivo}. */
	private static Map<String, String[]> leFisicosGravados(Connection conn, int parmIdPresenca) throws SQLException {
		PreparedStatement ps = conn
				.prepareStatement("select id_jogador, id_treino, estado, motivo from presenca_fisico where id_presenca = ?");
		ps.setInt(1, parmIdPresenca);
		ResultSet rs = ps.executeQuery();
		Map<String, String[]> gravados = new HashMap<>();
		while (rs.next()) {
			gravados.put(chaveFisico(rs.getInt(1), rs.getInt(2)), new String[] { rs.getString(3), rs.getString(4) });
		}
		return gravados;
	}

	private static Map<Integer, String> rotulosFisicos(List<Map<String, Object>> parmFisicos) {
		Map<Integer, String> rotulos = new HashMap<>();
		if (parmFisicos != null) {
			for (Map<String, Object> f : parmFisicos) {
				rotulos.put((Integer) f.get("idFisico"), "Físico " + f.get("horaInicio"));
			}
		}
		return rotulos;
	}

	/**
	 * presenca-fisico: so jogadores com fisicos != null. Cada fisico tem de estar ligado ao
	 * treino da presenca, o jogador tem de o fazer (ou ja ter estado gravado), estado
	 * conhecido, motivo ate 100 e sem repetidos. Qualquer falha: 400, nada gravado.
	 */
	static void validaFisicos(List<PresencaJogadorData> parmJogadores, List<Map<String, Object>> parmFisicos,
			Map<String, String[]> parmGravados) {
		if (parmJogadores == null) {
			return;
		}
		Map<Integer, Set<Integer>> participantes = new HashMap<>();
		if (parmFisicos != null) {
			for (Map<String, Object> f : parmFisicos) {
				@SuppressWarnings("unchecked")
				List<Integer> part = (List<Integer>) f.get("participantes");
				participantes.put((Integer) f.get("idFisico"), new HashSet<>(part));
			}
		}
		for (PresencaJogadorData j : parmJogadores) {
			if (j == null || j.getFisicos() == null) {
				continue;
			}
			Set<Integer> vistos = new HashSet<>();
			for (PresencaJogadorFisicoData f : j.getFisicos()) {
				if (f == null || !participantes.containsKey(f.getIdFisico())) {
					throw new PedidoInvalidoException("Treino físico inválido: " + (f == null ? "" : f.getIdFisico()));
				}
				if (!participantes.get(f.getIdFisico()).contains(j.getId_jogador())
						&& !parmGravados.containsKey(chaveFisico(j.getId_jogador(), f.getIdFisico()))) {
					throw new PedidoInvalidoException(
							"O jogador " + j.getId_jogador() + " não faz o físico " + f.getIdFisico() + ".");
				}
				if (f.getEstado() == null || !ESTADOS_FISICO.contains(f.getEstado())) {
					throw new PedidoInvalidoException("Estado do físico inválido: " + f.getEstado());
				}
				if (f.getMotivo() != null && f.getMotivo().length() > 100) {
					throw new PedidoInvalidoException("O motivo tem no máximo 100 caracteres.");
				}
				if (!vistos.add(f.getIdFisico())) {
					throw new PedidoInvalidoException("Físico repetido para o jogador " + j.getId_jogador() + ".");
				}
			}
		}
	}

	/**
	 * presenca-fisico: para cada jogador com fisicos != null, a lista substitui os estados
	 * gravados. Com parmIdUtilizador, as diferencas vao para o historico. Sem commit.
	 */
	static void gravaFisicos(Connection conn, int parmIdPresenca, List<PresencaJogadorData> parmJogadores,
			Map<String, String[]> parmGravados, Integer parmIdUtilizador, Map<Integer, String> parmRotulos)
			throws SQLException {
		if (parmJogadores == null) {
			return;
		}
		PreparedStatement psApaga = conn
				.prepareStatement("delete from presenca_fisico where id_presenca = ? and id_jogador = ?");
		PreparedStatement psInsere = conn.prepareStatement(
				"insert into presenca_fisico(id_presenca, id_treino, id_jogador, estado, motivo) values (?,?,?,?,?)");
		for (PresencaJogadorData j : parmJogadores) {
			if (j.getFisicos() == null) {
				continue;
			}
			psApaga.setInt(1, parmIdPresenca);
			psApaga.setInt(2, j.getId_jogador());
			psApaga.executeUpdate();
			Map<Integer, String> novos = new HashMap<>();
			for (PresencaJogadorFisicoData f : j.getFisicos()) {
				String motivo = f.getMotivo() == null ? "" : f.getMotivo();
				psInsere.setInt(1, parmIdPresenca);
				psInsere.setInt(2, f.getIdFisico());
				psInsere.setInt(3, j.getId_jogador());
				psInsere.setString(4, f.getEstado());
				psInsere.setString(5, motivo);
				psInsere.executeUpdate();
				novos.put(f.getIdFisico(), textoFisico(f.getEstado(), motivo));
			}
			if (parmIdUtilizador == null) {
				continue;
			}
			Map<Integer, String> antigos = new HashMap<>();
			for (Map.Entry<String, String[]> g : parmGravados.entrySet()) {
				if (g.getKey().startsWith(j.getId_jogador() + "_")) {
					antigos.put(Integer.valueOf(g.getKey().substring(g.getKey().indexOf('_') + 1)),
							textoFisico(g.getValue()[0], g.getValue()[1]));
				}
			}
			Set<Integer> ids = new java.util.TreeSet<>(antigos.keySet());
			ids.addAll(novos.keySet());
			for (Integer idFisico : ids) {
				String antes = antigos.getOrDefault(idFisico, "—");
				String depois = novos.getOrDefault(idFisico, "—");
				if (!antes.equals(depois)) {
					registaHistorico(conn, parmIdPresenca, parmIdUtilizador,
							parmRotulos.getOrDefault(idFisico, "Físico") + " | " + j.getNome_jogador() + ": " + antes
									+ " => " + depois);
				}
			}
		}
	}

	private static String textoFisico(String parmEstado, String parmMotivo) {
		return parmMotivo == null || parmMotivo.isEmpty() ? parmEstado : parmEstado + " (" + parmMotivo + ")";
	}

	/** Le os estados dos fisicos das presencas indicadas e junta-os aos jogadores (lista vazia se nao houver). */
	private static void juntaFisicos(Connection conn, List<PresencaData> parmPresencas) throws SQLException {
		Map<String, PresencaJogadorData> porChave = new HashMap<>();
		List<Integer> ids = new ArrayList<>();
		for (PresencaData p : parmPresencas) {
			if (p == null) {
				continue;
			}
			ids.add(p.getId());
			for (PresencaJogadorData j : p.getJogadoresPresenca()) {
				j.setFisicos(new ArrayList<>());
				porChave.put(p.getId() + "_" + j.getId_jogador(), j);
			}
		}
		if (ids.isEmpty()) {
			return;
		}
		PreparedStatement ps = conn.prepareStatement("select pf.id_presenca, pf.id_jogador, pf.id_treino, f.hora_inicio, "
				+ "pf.estado, pf.motivo from presenca_fisico pf inner join treino f on f.id = pf.id_treino "
				+ "where pf.id_presenca in (" + String.join(",", java.util.Collections.nCopies(ids.size(), "?"))
				+ ") order by f.hora_inicio");
		for (int i = 0; i < ids.size(); i++) {
			ps.setInt(i + 1, ids.get(i));
		}
		ResultSet rs = ps.executeQuery();
		while (rs.next()) {
			PresencaJogadorData j = porChave.get(rs.getInt(1) + "_" + rs.getInt(2));
			if (j != null) {
				j.getFisicos().add(new PresencaJogadorFisicoData(rs.getInt(3), rs.getString(5), rs.getString(6),
						rs.getString(4)));
			}
		}
	}

	/**
	 * Elimina uma ficha de presenças e todos os seus dados associados
	 * (jogadores, staff e histórico). A operação é efetuada dentro de uma
	 * transação para garantir a consistência dos dados.
	 *
	 * @param parmIdPresenca id da ficha de presenças a eliminar
	 * @return true se a ficha foi eliminada, false caso contrário
	 */
	public boolean deletePresenca(int parmIdPresenca, int parmIdUtilizador) {

		Connection conn = null;

		try {
			conn = dbUtils.getConnection();
			conn.setAutoCommit(false);

			// Micro Ciclo (R18): o treino ligado volta a Aprovado, com historico. Lido antes
			// do delete porque a FK ON DELETE SET NULL o desligaria sem registo.
			PreparedStatement psTreinos = conn
					.prepareStatement("select id, id_micro_ciclo from treino where id_presenca = ?");
			psTreinos.setInt(1, parmIdPresenca);
			ResultSet rsTreinos = psTreinos.executeQuery();
			PreparedStatement psHistoricoTreino = conn.prepareStatement("insert into micro_ciclo_historico("
					+ "id_micro_ciclo, id_treino, `data`, id_utilizador, alteracao) values (?, ?, now(), ?, ?)");
			while (rsTreinos.next()) {
				psHistoricoTreino.setInt(1, rsTreinos.getInt("id_micro_ciclo"));
				psHistoricoTreino.setInt(2, rsTreinos.getInt("id"));
				psHistoricoTreino.setInt(3, parmIdUtilizador);
				psHistoricoTreino.setString(4, "Presença eliminada: o treino volta a Aprovado");
				psHistoricoTreino.executeUpdate();
			}
			PreparedStatement psDesliga = conn
					.prepareStatement("update treino set id_presenca = null, versao = versao + 1 where id_presenca = ?");
			psDesliga.setInt(1, parmIdPresenca);
			psDesliga.executeUpdate();

			// apagar o historico da ficha de presencas
			PreparedStatement psHistorico = conn
					.prepareStatement("delete from presencas_historico where id_presenca = ?");
			psHistorico.setInt(1, parmIdPresenca);
			psHistorico.executeUpdate();
			psHistorico.close();

			PreparedStatement psFisico = conn.prepareStatement("delete from presenca_fisico where id_presenca = ?");
			psFisico.setInt(1, parmIdPresenca);
			psFisico.executeUpdate();

			// apagar os jogadores associados à ficha de presencas
			PreparedStatement psJogadores = conn
					.prepareStatement("delete from presenca_jogador where id_presenca = ?");
			psJogadores.setInt(1, parmIdPresenca);
			psJogadores.executeUpdate();
			psJogadores.close();

			// apagar o staff associado à ficha de presencas
			PreparedStatement psStaff = conn
					.prepareStatement("delete from presenca_staff where id_presenca = ?");
			psStaff.setInt(1, parmIdPresenca);
			psStaff.executeUpdate();
			psStaff.close();

			// apagar a ficha de presencas
			PreparedStatement psPresenca = conn.prepareStatement("delete from presencas where id = ?");
			psPresenca.setInt(1, parmIdPresenca);
			int rowsAffected = psPresenca.executeUpdate();
			psPresenca.close();

			conn.commit();
			dbUtils.closeConnection(conn);
			conn = null; // to avoid closing again in catch

			return rowsAffected > 0;

		} catch (SQLException e) {
			e.printStackTrace();
			if (conn != null) {
				try {
					conn.rollback();
				} catch (Exception ex) {
					// ignore
				}
				try {
					dbUtils.closeConnection(conn);
				} catch (Exception ex) {
					// ignore
				}
			}
		}

		return false;
	}

	static void registaHistorico(Connection conn, int idPresenca, int idUtilizador, String alteracao)
			throws SQLException {
		PreparedStatement preparedStatement = conn.prepareStatement("insert presencas_historico values (?, now(), ?, ?)");
		preparedStatement.setInt(1, idPresenca);
		preparedStatement.setInt(2, idUtilizador);
		preparedStatement.setString(3, alteracao);
		preparedStatement.executeUpdate();
	}

	public void sendEmailPresencaRegisto(PresencaData parmPresencaData, String parmTenantId) {
		sendEmailPresencaRegisto(parmPresencaData, parmTenantId, false);
	}

	/**
	 * @param parmSemMotivos decisao do dono: na presenca marcada a partir de um treino
	 *                       o email nao leva os motivos (nem categoria nem texto)
	 */
	public void sendEmailPresencaRegisto(PresencaData parmPresencaData, String parmTenantId, boolean parmSemMotivos) {
		sendEmailPresencaRegisto(parmPresencaData, parmTenantId, parmSemMotivos, java.util.Set.of());
	}

	/** @param parmSemMotivoJogadores indisponibilidades (Z15): jogadores cujo motivo nao vai no email */
	public void sendEmailPresencaRegisto(PresencaData parmPresencaData, String parmTenantId, boolean parmSemMotivos,
			java.util.Set<Integer> parmSemMotivoJogadores) {

		String destinatario = "nunooliveira8@gmail.com"; // substituir pelo email real
		String assunto = "Sports Manager - Registo de Presença";

		String htmlCorpo = "<!DOCTYPE html>"
				+ "<html lang='pt'>"
				+ "<head>"
				+ "<meta charset='UTF-8'/>"
				+ "<style>"
				+ "body { font-family: Arial, sans-serif; background-color: #f4f6f8; margin: 0; padding: 20px; }"
				+ ".container { max-width: 600px; margin: 0 auto; background: #ffffff; border-radius: 8px; "
				+ "box-shadow: 0 2px 8px rgba(0,0,0,0.1); padding: 20px; }"
				+ "h1 { color: #2c3e50; text-align: center; }"
				+ "p { font-size: 14px; color: #333; line-height: 1.5; }"
				+ ".details { margin: 20px 0; padding: 15px; background: #f9f9f9; border-radius: 6px; }"
				+ ".details p { margin: 6px 0; }"
				+ ".players { margin-top: 20px; }"
				+ ".player-card { padding: 10px; border-bottom: 1px solid #ddd; }"
				+ ".player-card:last-child { border-bottom: none; }"
				+ ".footer { margin-top: 30px; text-align: center; font-size: 12px; color: #888; }"
				+ "</style>"
				+ "</head>"
				+ "<body>"
				+ "<div class='container'>"
				+ "<h1>✅ Registo de Presença</h1>"
				+ "<p>Olá,</p>"
				+ "<p>Este email é para confirmar que a sua presença foi registada com sucesso.</p>"
				+ "<div class='details'>"
				+ "<p><strong>ID Presença:</strong> " + parmPresencaData.getId() + "</p>"
				+ "<p><strong>Clube:</strong> "
				+ tenantProperties.getTenant_id().get(String.valueOf(parmTenantId)).get("name") + "</p>"
				+ "<p><strong>Equipa:</strong> " + parmPresencaData.getEscalao_descricao() + "</p>"
				+ "<p><strong>Data:</strong> " + parmPresencaData.getData() + "</p>"
				+ "<p><strong>Hora:</strong> " + parmPresencaData.getHora() + "</p>"
				+ "<p><strong>Registado por:</strong> " + parmPresencaData.getUser_criacao() + "</p>"
				+ "</div>"
				+ "<div class='players'>"
				+ "<h3>👥 Jogadores</h3>";

		for (PresencaJogadorData jogador : parmPresencaData.getJogadoresPresenca()) {
			htmlCorpo += "<div class='player-card'>"
					+ "<strong>" + jogador.getNome_jogador() + "</strong><br/>"
					+ "Estado: " + jogador.getEstado()
					+ (!parmSemMotivos && !parmSemMotivoJogadores.contains(jogador.getId_jogador())
							&& jogador.getMotivo() != null && !jogador.getMotivo().isEmpty()
							? " | Motivo: " + jogador.getMotivo()
							: "")
					+ "</div>";
		}

		// presenca-fisico: ausentes em cada fisico, so nomes (sem motivos)
		if (parmPresencaData.getFisicos() != null) {
			for (Map<String, Object> f : parmPresencaData.getFisicos()) {
				List<String> ausentes = new ArrayList<>();
				for (PresencaJogadorData jogador : parmPresencaData.getJogadoresPresenca()) {
					if (jogador.getFisicos() == null) {
						continue;
					}
					for (PresencaJogadorFisicoData jf : jogador.getFisicos()) {
						if (jf.getIdFisico() == (Integer) f.get("idFisico") && jf.getEstado().startsWith("Ausente")) {
							ausentes.add(jogador.getNome_jogador());
						}
					}
				}
				if (!ausentes.isEmpty()) {
					htmlCorpo += "<p><strong>Físico " + f.get("horaInicio") + "</strong> – ausentes: "
							+ String.join(", ", ausentes) + "</p>";
				}
			}
		}

		htmlCorpo += "</div>"
				+ "<div class='footer'>"
				+ "<p>Obrigado,<br/><strong>Equipa Sports Manager</strong></p>"
				+ "</div>"
				+ "</div>"
				+ "</body></html>";

		emailService.enviarEmailHtml(destinatario, assunto, htmlCorpo);
	}

}
