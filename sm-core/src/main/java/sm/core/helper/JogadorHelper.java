package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import sm.core.data.ContadorPresencaData;
import sm.core.data.DesativacaoPreviewData;
import sm.core.data.ElementoSeleccao;
import sm.core.data.FichaJogadorPresencasData;
import sm.core.data.JogadorData;
import sm.core.security.AcessoNegadoException;
import sm.core.security.ConflitoException;
import sm.core.security.PedidoInvalidoException;

@Component
public class JogadorHelper {

	private static final Logger log = LoggerFactory.getLogger(JogadorHelper.class);

	private final DBUtils dbUtils;

	public JogadorHelper(DBUtils dbUtils) {
		this.dbUtils = dbUtils;
	}

	public JogadorData getJogadorbyID(int parmId) {

		
		JogadorData jogadorData = null;
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("SELECT j.*, ju.id_principal, jp.nome nome_principal FROM jogador j "
							+ "left join jogador_unificacao ju on ju.id_secundario = j.id "
							+ "left join jogador jp on jp.id = ju.id_principal WHERE j.id=?");

			preparedStatement.setInt(1, parmId);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {
				if (jogadorData == null) {
					jogadorData = new JogadorData(rs.getInt("id"), rs.getString("nome"), rs.getString("nome_completo"),
							rs.getInt("data_nascimento"), rs.getString("email"), rs.getString("telemovel"),
							rs.getString("pai_nome"), rs.getString("pai_email"), rs.getString("pai_telemovel"),
							rs.getString("mae_nome"), rs.getString("mae_email"), rs.getString("mae_telemovel"),
							rs.getString("morada"), rs.getString("cidade"), rs.getString("codigo_postal"),
							rs.getString("observacoes"), rs.getString("numero"), rs.getString("cc"), rs.getInt("nif"),
							rs.getInt("licença"), rs.getInt("tenant_id"));
					jogadorData.setEstado(rs.getString("estado"));
					jogadorData.setGuarda_redes(rs.getBoolean("guarda_redes"));
					int idPrincipal = rs.getInt("id_principal");
					if (!rs.wasNull()) {
						jogadorData.setIdUnificadoEm(idPrincipal);
						jogadorData.setNomeUnificadoEm(rs.getString("nome_principal"));
					}
				}

			}

			return jogadorData;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}

	public ArrayList<FichaJogadorPresencasData> getFaltasByJogador(int parmId) {

		
		ArrayList<FichaJogadorPresencasData> faltas = new ArrayList<FichaJogadorPresencasData>();
		FichaJogadorPresencasData tmpFalta = null;

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select j.id, j.nome , ee.id, ee.nome , pj.estado , pj.motivo , p.`data` , p.hora from jogador j \r\n"
							+ "inner join presenca_jogador pj on j.id=pj.id_jogador \r\n"
							+ "inner join presencas p on pj.id_presenca =p.id\r\n"
							+ "inner join escalao_epoca ee on ee.id =p.id_equipa\r\n"
							+ "inner join epoca e on e.id=ee.id_epoca \r\n"
							+ "where e.estado =1 and (pj.estado like 'Ausente%' or pj.estado like 'Lesão') " + "and j.id=?\r\n"
							+ "order by data, hora");

			preparedStatement.setInt(1, parmId);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				tmpFalta = new FichaJogadorPresencasData(rs.getInt("j.id"), rs.getString("j.nome"), rs.getInt("ee.id"),
						rs.getString("ee.nome"), rs.getString("pj.estado"), rs.getString("pj.motivo"),
						rs.getInt("p.data"), rs.getString("p.hora"));
				faltas.add(tmpFalta);

			}

			// presenca-fisico: faltas/lesao nos fisicos ligados (hora = inicio do fisico)
			preparedStatement = conn.prepareStatement("select j.id, j.nome, ee.id, ee.nome, pf.estado, pf.motivo, "
					+ "p.`data`, f.hora_inicio from presenca_fisico pf "
					+ "inner join presenca_jogador pj on pj.id_presenca = pf.id_presenca and pj.id_jogador = pf.id_jogador "
					+ "inner join jogador j on j.id = pf.id_jogador inner join presencas p on p.id = pf.id_presenca "
					+ "inner join treino f on f.id = pf.id_treino inner join escalao_epoca ee on ee.id = p.id_equipa "
					+ "inner join epoca e on e.id = ee.id_epoca "
					+ "where e.estado = 1 and (pf.estado like 'Ausente%' or pf.estado like 'Lesão') and pf.id_jogador = ?");
			preparedStatement.setInt(1, parmId);
			rs = preparedStatement.executeQuery();
			while (rs.next()) {
				tmpFalta = new FichaJogadorPresencasData(rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getString(4),
						rs.getString(5), rs.getString(6), rs.getInt(7), rs.getString(8));
				tmpFalta.setTipo("FISICO");
				faltas.add(tmpFalta);
			}
			faltas.sort(java.util.Comparator.comparingInt(FichaJogadorPresencasData::getData)
					.thenComparing(FichaJogadorPresencasData::getHora, java.util.Comparator.nullsFirst(String::compareTo)));

			return faltas;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}

	public ArrayList<ContadorPresencaData> getPresencasByJogador(int parmId) {

		
		ArrayList<ContadorPresencaData> presencaPorEscalao = new ArrayList<ContadorPresencaData>();
		ContadorPresencaData tmpContadorPorEscalao = null;

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select id_jogador, ee.nome, mid(data, 5, 2) mes, count(*) from presenca_jogador pj\r\n"
							+ "inner join presencas p ON p.id =pj.id_presenca\r\n"
							+ "inner join escalao_epoca ee on ee.id=p.id_equipa  \r\n"
							+ "inner join epoca e on e.id=ee.id_epoca and e.estado ='1'\r\n" + "where id_jogador =?\r\n"
							+ "and pj.estado='Presente' \r\n" + "group by ee.nome, mid(data, 5, 2)\r\n"
							+ "order by 1, 2, 3");

			preparedStatement.setInt(1, parmId);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			int tmpMes = 0;

			while (rs.next()) {
				tmpMes = 0;
				if (tmpContadorPorEscalao == null) {
					tmpContadorPorEscalao = new ContadorPresencaData(rs.getInt(1), rs.getString(2), 0, 0, 0, 0, 0, 0, 0,
							0, 0, 0, 0, 0);
				}
				if (!tmpContadorPorEscalao.getEscalao().equals(rs.getString(2))) {
					presencaPorEscalao.add(tmpContadorPorEscalao);
					tmpContadorPorEscalao = new ContadorPresencaData(rs.getInt(1), rs.getString(2), 0, 0, 0, 0, 0, 0, 0,
							0, 0, 0, 0, 0);
				}

				tmpMes = rs.getInt(3);
				switch (tmpMes) {
					case 1: {
						tmpContadorPorEscalao.setJan(rs.getInt(4));
						break;
					}
					case 2: {
						tmpContadorPorEscalao.setFev(rs.getInt(4));
						break;
					}
					case 3: {
						tmpContadorPorEscalao.setMar(rs.getInt(4));
						break;
					}
					case 4: {
						tmpContadorPorEscalao.setAbr(rs.getInt(4));
						break;
					}
					case 5: {
						tmpContadorPorEscalao.setMai(rs.getInt(4));
						break;
					}
					case 6: {
						tmpContadorPorEscalao.setJun(rs.getInt(4));
						break;
					}
					case 7: {
						tmpContadorPorEscalao.setJul(rs.getInt(4));
						break;
					}
					case 8: {
						tmpContadorPorEscalao.setAgo(rs.getInt(4));
						break;
					}
					case 9: {
						tmpContadorPorEscalao.setSet(rs.getInt(4));
						break;
					}
					case 10: {
						tmpContadorPorEscalao.setOut(rs.getInt(4));
						break;
					}
					case 11: {
						tmpContadorPorEscalao.setNov(rs.getInt(4));
						break;
					}
					case 12: {
						tmpContadorPorEscalao.setDez(rs.getInt(4));
						break;
					}
					default:
						throw new IllegalArgumentException("Unexpected value: " + tmpMes);
				}

			}
			presencaPorEscalao.add(tmpContadorPorEscalao);

			return presencaPorEscalao;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}

	public ArrayList<ElementoSeleccao> getJogadorDisponiveis(int parmIdEscalao, boolean allJogadores,
			int parmTenandId) {

		try (Connection conn = dbUtils.getConnection()) {
		ElementoSeleccao jogador = null;
		PreparedStatement preparedStatement = null;
		ArrayList<ElementoSeleccao> jogadoresDisponiveis = new ArrayList<ElementoSeleccao>();
		
			if (!allJogadores) {
				
				preparedStatement = conn.prepareStatement("select j.id, j.nome, ee.nome, j.guarda_redes  from jogador j \r\n"
						+ "inner join escalao_epoca_jogador eej on j.id =eej.id_jogador \r\n"
						+ "inner join escalao_epoca ee ON ee.id =eej.id_escalao_epoca\r\n"
						+ "inner join epoca e on e.id =ee.id_epoca where  e.estado =1\r\n"
								+ "and not exists (select * from escalao_epoca_jogador x  where \r\n"
								+ "x.id_jogador = eej.id_jogador AND x.id_escalao_epoca =?)\r\n"
								+ "and j.tenant_id =? and j.estado = '1'");

				preparedStatement.setInt(1, parmIdEscalao);
				preparedStatement.setInt(2, parmTenandId);
				ResultSet rs = preparedStatement.executeQuery();

				if (rs == null) {
					return null;
				}

				while (rs.next()) {

					jogador = new ElementoSeleccao(rs.getInt("j.id"), rs.getString("j.nome"), rs.getString("ee.nome"));
					jogador.setGr(rs.getBoolean("j.guarda_redes"));
					jogadoresDisponiveis.add(jogador);

				}
			} else {

				preparedStatement = conn.prepareStatement("select j.id, j.nome, \"\", j.guarda_redes from jogador j \r\n"
								+ "where estado='1' and j.tenant_id =?");

				preparedStatement.setInt(1, parmTenandId);
				ResultSet rs = preparedStatement.executeQuery();

				if (rs == null) {
					return null;
				}

				while (rs.next()) {

					jogador = new ElementoSeleccao(rs.getInt("j.id"), rs.getString("j.nome"), "");
					jogador.setGr(rs.getBoolean("j.guarda_redes"));
					jogadoresDisponiveis.add(jogador);

				}

			}

			return jogadoresDisponiveis;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}

	public ArrayList<ElementoSeleccao> getAllJogadorAtivo(int parmTenantID) {

		
		ElementoSeleccao jogador = null;
		ArrayList<ElementoSeleccao> jogadoresDisponiveis = new ArrayList<ElementoSeleccao>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select *from jogador where estado='1' and tenant_id=? ");

			preparedStatement.setInt(1, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				jogador = new ElementoSeleccao(rs.getInt("id"), rs.getString("nome"), "");
				jogadoresDisponiveis.add(jogador);

			}

			return jogadoresDisponiveis;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}

	public boolean updateJogador(JogadorData parmJogador, int parmIdUtilizador) {

		
		JogadorData jogadorData = new JogadorData();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("SELECT * FROM jogador WHERE id=?");

			preparedStatement.setInt(1, parmJogador.getId());
			ResultSet rs = preparedStatement.executeQuery();

			while (rs.next()) {
				jogadorData = new JogadorData(rs.getInt("id"), rs.getString("nome"), rs.getString("nome_completo"),
						rs.getInt("data_nascimento"), rs.getString("email"), rs.getString("telemovel"),
						rs.getString("pai_nome"), rs.getString("pai_email"), rs.getString("pai_telemovel"),
						rs.getString("mae_nome"), rs.getString("mae_email"), rs.getString("mae_telemovel"),
						rs.getString("morada"), rs.getString("cidade"), rs.getString("codigo_postal"),
						rs.getString("observacoes"), rs.getString("numero"), rs.getString("cc"), rs.getInt("nif"),
						rs.getInt("licença"), rs.getInt("tenant_id"));
				jogadorData.setGuarda_redes(rs.getBoolean("guarda_redes"));

			}

			// Realiza a comparação campo a campo e regita no histórico.
			// guarda-redes: null = nao veio no pedido, nao muda nem fica no historico
			if (parmJogador.getGuarda_redes() != null
					&& !parmJogador.getGuarda_redes().equals(Boolean.TRUE.equals(jogadorData.getGuarda_redes()))) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Guarda-redes",
						simNao(Boolean.TRUE.equals(jogadorData.getGuarda_redes())), simNao(parmJogador.getGuarda_redes()));
			}
			if (!parmJogador.getNome().equals(jogadorData.getNome())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "nome", jogadorData.getNome(),
						parmJogador.getNome());

			}
			if (!parmJogador.getCC().equals(jogadorData.getCC())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "cc", jogadorData.getCC(),
						parmJogador.getCC());
			}
			if (!parmJogador.getCidade().equals(jogadorData.getCidade())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "cidade", jogadorData.getCidade(),
						parmJogador.getCidade());
			}
			if (!parmJogador.getCodigo_postal().equals(jogadorData.getCodigo_postal())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "código postal",
						jogadorData.getCodigo_postal(), parmJogador.getCodigo_postal());
			}
			if (parmJogador.getData_nascimento() != jogadorData.getData_nascimento()) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "data nascimento",
						String.valueOf(jogadorData.getData_nascimento()),
						String.valueOf(parmJogador.getData_nascimento()));
			}
			if (!parmJogador.getEmail().equals(jogadorData.getEmail())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "email", jogadorData.getEmail(),
						parmJogador.getEmail());
			}
			if (parmJogador.getLicenca() != jogadorData.getLicenca()) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "licença",
						String.valueOf(jogadorData.getLicenca()), String.valueOf(parmJogador.getLicenca()));
			}
			if (!parmJogador.getMae_email().equals(jogadorData.getMae_email())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Mãe - Email",
						jogadorData.getMae_email(), parmJogador.getMae_email());
			}
			if (!parmJogador.getMae_nome().equals(jogadorData.getMae_nome())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Mãe - Nome",
						jogadorData.getMae_nome(), parmJogador.getMae_nome());
			}
			if (!parmJogador.getMae_telemovel().equals(jogadorData.getMae_telemovel())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Mãe - Nome",
						jogadorData.getMae_telemovel(), parmJogador.getMae_telemovel());
			}
			if (!parmJogador.getPai_email().equals(jogadorData.getPai_email())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Pai - Email",
						jogadorData.getPai_email(), parmJogador.getPai_email());
			}
			if (!parmJogador.getPai_nome().equals(jogadorData.getPai_nome())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Pai - Nome",
						jogadorData.getPai_nome(), parmJogador.getPai_nome());
			}
			if (!parmJogador.getPai_telemovel().equals(jogadorData.getPai_telemovel())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Pai - Nome",
						jogadorData.getPai_telemovel(), parmJogador.getPai_telemovel());
			}
			if (!parmJogador.getMorada().equals(jogadorData.getMorada())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Morada", jogadorData.getMorada(),
						parmJogador.getMorada());
			}
			if (parmJogador.getNIF() != jogadorData.getNIF()) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "NIF",
						String.valueOf(jogadorData.getNIF()), String.valueOf(parmJogador.getNIF()));
			}
			if (!parmJogador.getNome_completo().equals(jogadorData.getNome_completo())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Nome Completo",
						jogadorData.getNome_completo(), parmJogador.getNome_completo());
			}
			if (!parmJogador.getNumero().equals(jogadorData.getNumero())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Numero", jogadorData.getNumero(),
						parmJogador.getNumero());
			}
			if (!parmJogador.getObservacoes().equals(jogadorData.getObservacoes())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Observações",
						jogadorData.getObservacoes(), parmJogador.getObservacoes());
			}
			if (!parmJogador.getTelemovel().equals(jogadorData.getTelemovel())) {
				registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Telemovel",
						jogadorData.getTelemovel(), parmJogador.getTelemovel());
			}

			// Atualiza a informação

			preparedStatement = conn.prepareStatement("update\r\n" + "	jogador\r\n" + "set\r\n" + "	nome =? ,\r\n"
							+ "	data_nascimento =? ,\r\n" + "	email =? ,\r\n" + "	telemovel =? ,\r\n"
							+ "	pai_nome =? ,\r\n" + "	pai_email =? ,\r\n" + "	pai_telemovel =? ,\r\n"
							+ "	mae_nome =? ,\r\n" + "	mae_email =? ,\r\n" + "	mae_telemovel =? ,\r\n"
							+ "	morada =? ,\r\n" + "	cidade =? ,\r\n" + "	codigo_postal =? ,\r\n"
							+ "	observacoes =? ,\r\n" + "	numero =? ,\r\n" + "	nome_completo =? ,\r\n"
							+ "	nif =? ,\r\n" + "	cc =? ,\r\n" + "	licença =? ,\r\n"
							+ "	guarda_redes = COALESCE(?, guarda_redes)\r\n" + "where\r\n" + "	id =?");

			preparedStatement.setString(1, parmJogador.getNome());
			preparedStatement.setInt(2, parmJogador.getData_nascimento());
			preparedStatement.setString(3, parmJogador.getEmail());
			preparedStatement.setString(4, parmJogador.getTelemovel());
			preparedStatement.setString(5, parmJogador.getPai_nome());
			preparedStatement.setString(6, parmJogador.getPai_email());
			preparedStatement.setString(7, parmJogador.getPai_telemovel());
			preparedStatement.setString(8, parmJogador.getMae_nome());
			preparedStatement.setString(9, parmJogador.getMae_email());
			preparedStatement.setString(10, parmJogador.getMae_telemovel());
			preparedStatement.setString(11, parmJogador.getMorada());
			preparedStatement.setString(12, parmJogador.getCidade());
			preparedStatement.setString(13, parmJogador.getCodigo_postal());
			preparedStatement.setString(14, parmJogador.getObservacoes());
			preparedStatement.setString(15, parmJogador.getNumero());
			preparedStatement.setString(16, parmJogador.getNome_completo());
			preparedStatement.setInt(17, parmJogador.getNIF());
			preparedStatement.setString(18, parmJogador.getCC());
			preparedStatement.setInt(19, parmJogador.getLicenca());
			if (parmJogador.getGuarda_redes() == null) {
				preparedStatement.setNull(20, Types.BOOLEAN);
			} else {
				preparedStatement.setBoolean(20, parmJogador.getGuarda_redes());
			}
			preparedStatement.setInt(21, parmJogador.getId());
			preparedStatement.executeUpdate();


			return true;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return false;
	}

	public int addJogador(JogadorData parmJogador, int parmTenantID, int parmIdUtilizador) {


		try (Connection conn = dbUtils.getConnection()) {
			// insert do jogador e historico na mesma transacao: se o historico falhar, o jogador nao fica gravado
			conn.setAutoCommit(false);
			try {
			int generatedId = insereJogador(conn, parmJogador, parmTenantID, parmIdUtilizador);

			conn.commit();
			return generatedId;

			} catch (SQLException | RuntimeException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}

		} catch (SQLException e) {
			log.error("addJogador | Erro SQL ao criar jogador (rollback feito)", e);
		}

		return 0;
	}

	/**
	 * Insert do jogador e historico de criacao na ligacao recebida (sem commit nem rollback).
	 * Devolve o id gerado (0 se nenhuma linha foi inserida).
	 */
	int insereJogador(Connection conn, JogadorData parmJogador, int parmTenantID, int parmIdUtilizador)
			throws SQLException {

		JogadorData jogadorData = new JogadorData();
		int generatedId = 0;

			PreparedStatement preparedStatement = conn.prepareStatement(
					"INSERT INTO jogador(nome, data_nascimento, email, telemovel, pai_nome, pai_email, pai_telemovel, mae_nome, mae_email, mae_telemovel, morada, cidade, codigo_postal, observacoes, numero, nome_completo, nif, cc, licença, tenant_id, estado, guarda_redes) VALUES\r\n"
							+ "	 (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,1,?)",
					Statement.RETURN_GENERATED_KEYS);

			preparedStatement.setString(1, parmJogador.getNome());
			preparedStatement.setInt(2, parmJogador.getData_nascimento());
			preparedStatement.setString(3, parmJogador.getEmail());
			preparedStatement.setString(4, parmJogador.getTelemovel());
			preparedStatement.setString(5, parmJogador.getPai_nome());
			preparedStatement.setString(6, parmJogador.getPai_email());
			preparedStatement.setString(7, parmJogador.getPai_telemovel());
			preparedStatement.setString(8, parmJogador.getMae_nome());
			preparedStatement.setString(9, parmJogador.getMae_email());
			preparedStatement.setString(10, parmJogador.getMae_telemovel());
			preparedStatement.setString(11, parmJogador.getMorada());
			preparedStatement.setString(12, parmJogador.getCidade());
			preparedStatement.setString(13, parmJogador.getCodigo_postal());
			preparedStatement.setString(14, parmJogador.getObservacoes());
			preparedStatement.setString(15, parmJogador.getNumero());
			preparedStatement.setString(16, parmJogador.getNome_completo());
			preparedStatement.setInt(17, parmJogador.getNIF());
			preparedStatement.setString(18, parmJogador.getCC());
			preparedStatement.setInt(19, parmJogador.getLicenca());
			preparedStatement.setInt(20, parmTenantID);
			preparedStatement.setBoolean(21, Boolean.TRUE.equals(parmJogador.getGuarda_redes()));

			int affectedRows = preparedStatement.executeUpdate();

			// Verifica se a inserção foi bem-sucedida
			if (affectedRows > 0) {
				// Obtém as chaves geradas
				try (ResultSet generatedKeys = preparedStatement.getGeneratedKeys()) {
					if (generatedKeys.next()) {
						generatedId = generatedKeys.getInt(1); // Obtém o ID gerado
						System.out.println("ID gerado: " + generatedId);

						parmJogador.setId(generatedId);

						// Realiza a comparação campo a campo e regita no histórico.

						// Realiza a comparação campo a campo e regita no histórico.

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Nome", jogadorData.getNome(),
								parmJogador.getNome());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "CC", jogadorData.getCC(),
								parmJogador.getCC());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Cidade",
								jogadorData.getCidade(), parmJogador.getCidade());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Código Postal",
								jogadorData.getCodigo_postal(), parmJogador.getCodigo_postal());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Data Nascimento",
								String.valueOf(jogadorData.getData_nascimento()),
								String.valueOf(parmJogador.getData_nascimento()));

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Email",
								jogadorData.getEmail(), parmJogador.getEmail());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Licença",
								String.valueOf(jogadorData.getLicenca()), String.valueOf(parmJogador.getLicenca()));

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Mãe - Email",
								jogadorData.getMae_email(), parmJogador.getMae_email());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Mãe - Nome",
								jogadorData.getMae_nome(), parmJogador.getMae_nome());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Mãe - Telemovel",
								jogadorData.getMae_telemovel(), parmJogador.getMae_telemovel());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Pai - Email",
								jogadorData.getPai_email(), parmJogador.getPai_email());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Pai - Nome",
								jogadorData.getPai_nome(), parmJogador.getPai_nome());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Pai - Telemovel",
								jogadorData.getPai_telemovel(), parmJogador.getPai_telemovel());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Morada",
								jogadorData.getMorada(), parmJogador.getMorada());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "NIF",
								String.valueOf(jogadorData.getNIF()), String.valueOf(parmJogador.getNIF()));

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Nome Completo",
								jogadorData.getNome_completo(), parmJogador.getNome_completo());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Numero",
								jogadorData.getNumero(), parmJogador.getNumero());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Observações",
								jogadorData.getObservacoes(), parmJogador.getObservacoes());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Telemovel",
								jogadorData.getTelemovel(), parmJogador.getTelemovel());

						registaHistorico(parmIdUtilizador, parmJogador.getId(), conn, "Guarda-redes", "",
								simNao(Boolean.TRUE.equals(parmJogador.getGuarda_redes())));

					} else {
						throw new SQLException("Falha ao obter o ID gerado.");
					}
				}
			}

		return generatedId;
	}

	/** O que fica pendente ao desativar (Q4, Q7): convocatorias futuras, convites e conta. */
	public DesativacaoPreviewData previewDesativar(int parmIdJogador, int parmTenantID) {
		try (Connection conn = dbUtils.getConnection()) {
			exigeJogadorDoTenant(conn, parmIdJogador, parmTenantID);
			DesativacaoPreviewData preview = new DesativacaoPreviewData();
			preview.jogosFuturos = conta(conn, "select count(*) from jogo_jogador jj inner join jogo g on g.id = jj.id_jogo "
					+ "where jj.id_jogador = ? and jj.estado = 'CONVOCADO' and g.data >= curdate() "
					+ "and coalesce(g.estado,'') <> 'CONCLUIDO'", parmIdJogador);
			preview.treinosFuturos = conta(conn, "select count(*) from treino_convocado tc inner join treino t on t.id = tc.id_treino "
					+ "where tc.id_jogador = ? and tc.estado = '1' and t.estado = 'APROVADO' and t.id_presenca is null "
					+ "and t.data >= " + new java.text.SimpleDateFormat("yyyyMMdd").format(new Date()), parmIdJogador);
			preview.convitesPendentes = conta(conn, "select count(*) from utilizadores_ativar where id_jogador = ? "
					+ "and tenant_id = " + parmTenantID + " and estado = '0'", parmIdJogador);
			preview.contaAtiva = conta(conn, "select count(*) from utilizadores where id_jogador = ? "
					+ "and tenant_id = " + parmTenantID + " and estado = '1'", parmIdJogador) > 0;
			return preview;
		} catch (SQLException e) {
			log.error("previewDesativar | Erro SQL", e);
		}
		return null;
	}

	/**
	 * Ativa ("1") ou desativa ("0") a ficha, com historico; ao desativar cancela os convites
	 * pendentes (Q7). Uma ficha unificada noutra nao pode ser reativada (Q1).
	 *
	 * @return {estado, convitesCancelados}, ou null em erro de BD (rollback feito)
	 */
	public Map<String, Object> mudaEstado(int parmIdJogador, int parmTenantID, String parmNovo, int parmIdUtilizador) {
		if (!"0".equals(parmNovo) && !"1".equals(parmNovo)) {
			throw new PedidoInvalidoException("Estado inválido.");
		}
		try (Connection conn = dbUtils.getConnection()) {
			conn.setAutoCommit(false);
			try {
				PreparedStatement ps = conn.prepareStatement(
						"select estado from jogador where id = ? and tenant_id = ? for update");
				ps.setInt(1, parmIdJogador);
				ps.setInt(2, parmTenantID);
				ResultSet rs = ps.executeQuery();
				if (!rs.next()) {
					throw new AcessoNegadoException();
				}
				String antigo = "1".equals(rs.getString("estado")) ? "1" : "0";

				if ("1".equals(parmNovo)) {
					ps = conn.prepareStatement("select ju.id_principal, jp.nome from jogador_unificacao ju "
							+ "inner join jogador jp on jp.id = ju.id_principal where ju.id_secundario = ?");
					ps.setInt(1, parmIdJogador);
					rs = ps.executeQuery();
					if (rs.next()) {
						throw new ConflitoException("Esta ficha foi unificada em " + rs.getString("nome") + " ("
								+ rs.getInt("id_principal") + ") e não pode ser reativada.");
					}
				}
				if (antigo.equals(parmNovo)) {
					throw new ConflitoException("1".equals(parmNovo) ? "O jogador já está ativo." : "O jogador já está inativo.");
				}

				ps = conn.prepareStatement("update jogador set estado = ? where id = ? and tenant_id = ?");
				ps.setString(1, parmNovo);
				ps.setInt(2, parmIdJogador);
				ps.setInt(3, parmTenantID);
				ps.executeUpdate();
				registaHistorico(parmIdUtilizador, parmIdJogador, conn, "estado", antigo, parmNovo);

				int cancelados = 0;
				if ("0".equals(parmNovo)) {
					ps = conn.prepareStatement("update utilizadores_ativar set estado = '2' "
							+ "where id_jogador = ? and tenant_id = ? and estado = '0'");
					ps.setInt(1, parmIdJogador);
					ps.setInt(2, parmTenantID);
					cancelados = ps.executeUpdate();
				}
				conn.commit();

				Map<String, Object> resultado = new LinkedHashMap<>();
				resultado.put("estado", parmNovo);
				resultado.put("convitesCancelados", cancelados);
				return resultado;
			} catch (SQLException | RuntimeException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}
		} catch (SQLException e) {
			log.error("mudaEstado | Erro SQL (rollback feito)", e);
		}
		return null;
	}

	/** 403 se o jogador nao existir no tenant. */
	static void exigeJogadorDoTenant(Connection conn, int parmIdJogador, int parmTenantID) throws SQLException {
		PreparedStatement ps = conn.prepareStatement("select 1 from jogador where id = ? and tenant_id = ?");
		ps.setInt(1, parmIdJogador);
		ps.setInt(2, parmTenantID);
		if (!ps.executeQuery().next()) {
			throw new AcessoNegadoException();
		}
	}

	/** count(*) com um unico parametro inteiro. */
	static int conta(Connection conn, String parmSql, int parmId) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(parmSql);
		ps.setInt(1, parmId);
		ResultSet rs = ps.executeQuery();
		return rs.next() ? rs.getInt(1) : 0;
	}

	private static String simNao(boolean valor) {
		return valor ? "Sim" : "Não";
	}

	void registaHistorico(int parmIdUtilizador, int id_Jogador, Connection conn, String campo,
			String valorAntigo, String valorNovo) throws SQLException {
		PreparedStatement preparedStatement;
		preparedStatement = conn.prepareStatement("insert into jogador_historico VALUES (?, ?, ?, ?, ?, ?)");

		preparedStatement.setInt(1, id_Jogador);
		preparedStatement.setString(2, campo);
		preparedStatement.setString(3, HistoricoUtils.truncaValor(valorAntigo));
		preparedStatement.setString(4, HistoricoUtils.truncaValor(valorNovo));
		Date date = new Date();
		preparedStatement.setString(5, String.valueOf(new Timestamp(date.getTime())));
		preparedStatement.setInt(6, parmIdUtilizador);
		preparedStatement.executeUpdate();
	}

}
