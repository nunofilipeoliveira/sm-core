package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Date;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import sm.core.data.ElementoSeleccao;
import sm.core.data.StaffData;

@Component
public class StaffHelper {

	private static final Logger log = LoggerFactory.getLogger(StaffHelper.class);

	private final DBUtils dbUtils;

	public StaffHelper(DBUtils dbUtils) {
		this.dbUtils = dbUtils;
	}

	public StaffData getStaffByID(int parmId) {

		
		StaffData staffData = null;
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select id, nome, nome_completo, telemovel, email, morada, codigo_postal, data_nascimento, id_jogador, licença from staff where id_jogador=0 and id=?\r\n"
							+ "union\r\n"
							+ "select staff.id, j.nome, j.nome_completo, j.telemovel, j.email, j.morada, j.codigo_postal, j.data_nascimento, id_jogador, staff.licença from staff\r\n"
							+ "inner join jogador j on j.id=staff.id_jogador \r\n" + "where id_jogador<>0 and staff.id=?");

			preparedStatement.setInt(1, parmId);
			preparedStatement.setInt(2, parmId);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {
				if (staffData == null) {
					staffData = new StaffData(rs.getInt("id"), rs.getString("nome"), rs.getString("nome_completo"),
							rs.getString("telemovel"), rs.getString("email"), rs.getString("morada"),
							rs.getString("codigo_postal"), rs.getInt("data_nascimento"), rs.getInt("id_jogador"), "",
							rs.getString("licença"));
				}

			}

			return staffData;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return null;
	}

	public boolean updateStaff(StaffData parmStaff, int parmIdUtilizador) {

		
		StaffData staffData = new StaffData();

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("SELECT * FROM staff WHERE id=?");

			preparedStatement.setInt(1, parmStaff.getId());
			ResultSet rs = preparedStatement.executeQuery();

			while (rs.next()) {
				staffData = new StaffData(rs.getInt("id"), rs.getString("nome"), rs.getString("nome_completo"),
						rs.getString("telemovel"), rs.getString("email"), rs.getString("morada"),
						rs.getString("codigo_postal"), rs.getInt("data_nascimento"));
				staffData.setLicenca(rs.getString("licença"));

			}

			// Realiza a comparação campo a campo e regita no histórico.
			String nomeAtual = staffData.getNome() != null ? staffData.getNome() : "";
			if (!parmStaff.getNome().equals(nomeAtual)) {
				registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Nome", nomeAtual,
						parmStaff.getNome());

			}

			String codigoPostalAtual = staffData.getCodigo_postal() != null ? staffData.getCodigo_postal() : "";
			if (!parmStaff.getCodigo_postal().equals(codigoPostalAtual)) {
				registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Código Postal",
						codigoPostalAtual, parmStaff.getCodigo_postal());
			}
			if (parmStaff.getData_nascimento() != staffData.getData_nascimento()) {
				registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Data Nascimento",
						String.valueOf(staffData.getData_nascimento()), String.valueOf(parmStaff.getData_nascimento()));
			}
			String emailAtual = staffData.getEmail() != null ? staffData.getEmail() : "";
			if (!parmStaff.getEmail().equals(emailAtual)) {
				registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Email", emailAtual,
						parmStaff.getEmail());
			}
			String moradaAtual = staffData.getMorada() != null ? staffData.getMorada() : "";
			if (!parmStaff.getMorada().equals(moradaAtual)) {
				registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Morada", moradaAtual,
						parmStaff.getMorada());
			}

			String nomeCompletoAtual = staffData.getNome_completo() != null ? staffData.getNome_completo() : "";
			if (!parmStaff.getNome_completo().equals(nomeCompletoAtual)) {
				registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Nome Completo",
						nomeCompletoAtual, parmStaff.getNome_completo());
			}

			String telemovelAtual = staffData.getTelemovel() != null ? staffData.getTelemovel() : "";
			if (!parmStaff.getTelemovel().equals(telemovelAtual)) {
				registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Telemovel", telemovelAtual,
						parmStaff.getTelemovel());
			}

			// o frontend antigo envia o texto "null"/"undefined" quando nao ha licenca (coluna decimal)
			String licencaPedido = parmStaff.getLicenca() != null ? parmStaff.getLicenca().trim() : "";
			parmStaff.setLicenca("null".equals(licencaPedido) || "undefined".equals(licencaPedido) ? "" : licencaPedido);
			String licencaAtual = staffData.getLicenca() != null ? staffData.getLicenca() : "";
			String licencaNova = parmStaff.getLicenca();
			if (!licencaAtual.equals(licencaNova)) {
				registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Licença",
						licencaAtual, licencaNova);
			}

			// Atualiza a informação

			preparedStatement = conn
					.prepareStatement("update\r\n" + "	staff \r\n" + "set\r\n" + "	nome =? ,\r\n"
							+ "	data_nascimento =? ,\r\n" + "	email =? ,\r\n" + "	telemovel =? ,\r\n"
							+ "	morada =? ,\r\n" + "	codigo_postal =? ,\r\n" + "	nome_completo =? ,\r\n"
							+ "	licença =? \r\n" + "where\r\n"
							+ "	id =?");

			preparedStatement.setString(1, parmStaff.getNome());
			preparedStatement.setInt(2, parmStaff.getData_nascimento());
			preparedStatement.setString(3, parmStaff.getEmail());
			preparedStatement.setString(4, parmStaff.getTelemovel());
			preparedStatement.setString(5, parmStaff.getMorada());
			preparedStatement.setString(6, parmStaff.getCodigo_postal());
			preparedStatement.setString(7, parmStaff.getNome_completo());
			String licencaValue = parmStaff.getLicenca();
			preparedStatement.setString(8, licencaValue == null || licencaValue.isEmpty() ? null : licencaValue);
			preparedStatement.setInt(9, parmStaff.getId());
			preparedStatement.executeUpdate();


			return true;

		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}

		return false;
	}

	public boolean addStaff(StaffData parmStaff, int parmTenantID, int parmIdUtilizador) {

		
		try (Connection conn = dbUtils.getConnection()) {
			// insert do staff e historico na mesma transacao: se o historico falhar, o staff nao fica gravado
			conn.setAutoCommit(false);
			try {
			insereStaff(conn, parmStaff, parmTenantID, parmIdUtilizador);

			conn.commit();
			return true;

			} catch (SQLException | RuntimeException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}

		} catch (SQLException e) {
			log.error("addStaff | Erro SQL ao criar staff (rollback feito)", e);
		}

		return false;
	}

	/**
	 * Insert do staff e historico de criacao na ligacao recebida (sem commit nem rollback).
	 * Devolve o id gerado (0 se nenhuma linha foi inserida).
	 */
	int insereStaff(Connection conn, StaffData parmStaff, int parmTenantID, int parmIdUtilizador)
			throws SQLException {

		StaffData staffData = new StaffData();
		int generatedId = 0;

			PreparedStatement preparedStatement = conn.prepareStatement(
					"INSERT INTO staff(nome,nome_completo,telemovel,email,morada,codigo_postal,data_nascimento,id_jogador, estado,tenant_id, licença) VALUES\r\n"
							+ "	 (?,?,?,?,?,?,?,0,1,?,?)",
					Statement.RETURN_GENERATED_KEYS);

			preparedStatement.setString(1, parmStaff.getNome());
			preparedStatement.setString(2, parmStaff.getNome_completo());
			preparedStatement.setString(3, parmStaff.getTelemovel());
			preparedStatement.setString(4, parmStaff.getEmail());
			preparedStatement.setString(5, parmStaff.getMorada());
			preparedStatement.setString(6, parmStaff.getCodigo_postal());
			preparedStatement.setInt(7, parmStaff.getData_nascimento());
			preparedStatement.setInt(8, parmTenantID);
			String licencaValue = parmStaff.getLicenca();
			preparedStatement.setString(9, licencaValue == null || licencaValue.isEmpty() ? null : licencaValue);
			int affectedRows = preparedStatement.executeUpdate();

			// Verifica se a inserção foi bem-sucedida
			if (affectedRows > 0) {
				// Obtém as chaves geradas
				try (ResultSet generatedKeys = preparedStatement.getGeneratedKeys()) {
					if (generatedKeys.next()) {
						generatedId = generatedKeys.getInt(1); // Obtém o ID gerado
						System.out.println("ID gerado: " + generatedId);

						parmStaff.setId(generatedId);

						// Realiza a comparação campo a campo e regita no histórico.

						registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Nome", staffData.getNome(),
								parmStaff.getNome());

						registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Código Postal",
								staffData.getCodigo_postal(), parmStaff.getCodigo_postal());

						registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Data Nascimento",
								String.valueOf(staffData.getData_nascimento()),
								String.valueOf(parmStaff.getData_nascimento()));

						registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Email",
								staffData.getEmail(), parmStaff.getEmail());

						registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Morada",
								staffData.getMorada(), parmStaff.getMorada());

						registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Nome Completo",
								staffData.getNome_completo(), parmStaff.getNome_completo());

						registaHistoricoStaff(parmIdUtilizador, parmStaff.getId(), conn, "Telemovel",
								staffData.getTelemovel(), parmStaff.getTelemovel());

					} else {
						throw new SQLException("Falha ao obter o ID gerado.");
					}
				}
			}

		return generatedId;
	}

	void registaHistoricoStaff(int parmIdUtilizador, int id_Staff, Connection conn, String campo,
			String valorAntigo, String valorNovo) throws SQLException {
		PreparedStatement preparedStatement;
		preparedStatement = conn.prepareStatement("insert into staff_historico VALUES (?, ?, ?, ?, ?, ?)");

		preparedStatement.setInt(1, id_Staff);
		preparedStatement.setString(2, campo);
		preparedStatement.setString(3, HistoricoUtils.truncaValor(valorAntigo));
		preparedStatement.setString(4, HistoricoUtils.truncaValor(valorNovo));
		Date date = new Date();
		preparedStatement.setString(5, String.valueOf(new Timestamp(date.getTime())));
		preparedStatement.setInt(6, parmIdUtilizador);
		preparedStatement.executeUpdate();
	}

	public ArrayList<ElementoSeleccao> getAllStaffAtivo(int parmTenantID) {
	
		
		ElementoSeleccao staff = null;
		ArrayList<ElementoSeleccao> staffDisponiveis = new ArrayList<ElementoSeleccao>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select id, nome from staff where estado='1' and tenant_id=? and id_jogador =0\r\n" + "union\r\n"
							+ "select s.id, j.nome from staff s \r\n" + "inner join jogador j on s.id_jogador =j.id\r\n"
							+ "where s.estado='1' and s.tenant_id=? and s.id_jogador <>0\r\n" + "order by 1 ");
	
			preparedStatement.setInt(1, parmTenantID);
			preparedStatement.setInt(2, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();
	
			if (rs == null) {
				return null;
			}
	
			while (rs.next()) {
	
				staff = new ElementoSeleccao(rs.getInt("id"), rs.getString("nome"), "");
				staffDisponiveis.add(staff);
	
			}

			return staffDisponiveis;
	
		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
	
		return null;
	}

	public ArrayList<ElementoSeleccao> getAllStaffAtivoDisponivel(int parmTenantID, int parmIDEquipa) {
	
		
		ElementoSeleccao staff = null;
		ArrayList<ElementoSeleccao> staffDisponiveis = new ArrayList<ElementoSeleccao>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement("select * from (\r\n"
					+ "select id, nome from staff where estado='1' and tenant_id=? and id_jogador =0\r\n" + "union\r\n"
					+ "select s.id, j.nome from staff s\r\n" + "inner join jogador j on s.id_jogador =j.id\r\n"
					+ "where s.estado='1' and s.tenant_id=? and s.id_jogador <>0\r\n" + "order by 1 \r\n" + ") a \r\n"
					+ "where \r\n" + "not exists (select * from escalao_epoca_staff X \r\n" + "where \r\n"
					+ "X.id_staff  = a.id  AND\r\n" + "X.id_escalao_epoca = ?)");
	
			preparedStatement.setInt(1, parmTenantID);
			preparedStatement.setInt(2, parmTenantID);
			preparedStatement.setInt(3, parmIDEquipa);
			ResultSet rs = preparedStatement.executeQuery();
	
			if (rs == null) {
				return null;
			}
	
			while (rs.next()) {
	
				staff = new ElementoSeleccao(rs.getInt("id"), rs.getString("nome"), "");
				staffDisponiveis.add(staff);
	
			}
	
			return staffDisponiveis;
	
		} catch (SQLException e) {
			// TODO Auto-generated catch block
			e.printStackTrace();
		}
	
		return null;
	}

}
