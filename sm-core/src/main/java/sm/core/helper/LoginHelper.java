package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import sm.core.config.Auth;
import sm.core.config.SecurityProperties;
import sm.core.data.AcessoAtletaData;
import sm.core.data.AssociacaoStaffData;
import sm.core.data.ConviteAtletaData;
import sm.core.data.ConviteStaffData;
import sm.core.data.EscalaoData;
import sm.core.data.FichaAtletaAdminData;
import sm.core.data.HistoricoLoginData;
import sm.core.data.LoginData;
import sm.core.data.UtilizadorData;
import sm.core.data.UtilizadorParaAtivarData;
import sm.core.security.AcessoNegadoException;
import sm.core.security.ConflitoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;
import sm.core.utils.EmailConviteTemplate;
import sm.core.utils.EmailService;
import sm.core.utils.PasswordUtils;
import sm.core.utils.TenantProperties;
import sm.core.utils.TokenGenerator;
import sm.core.utils.TokenValidator;

@Component
public class LoginHelper {

	private static final Logger log = LoggerFactory.getLogger(LoginHelper.class);

	@Autowired
	private TenantProperties tenantProperties;


	private final DBUtils dbUtils;

	public LoginHelper(DBUtils dbUtils) {
		this.dbUtils = dbUtils;

	}

	@Autowired
	private EmailService emailService;

	@Autowired
	private SecurityProperties securityProperties;

	@Autowired
	private AutorizacaoHelper autorizacaoHelper;

	@Autowired
	private PasskeyHelper passkeyHelper;

	public boolean isAuthenticated(String token) {

		boolean isValid = TokenValidator.isTokenValid(token);
		if (isValid) {
			log.info("O token e valido.");
			return true;
		} else {
			log.info("O token e invalido.");
			return false;
		}

	}

	/**
	 * Ponto unico (R23) que decide se o tenant aceita contas ATLETA (login, convite e
	 * ativacao). Para ja so com a autenticacao ativa e em ENFORCE e a autorizacao em
	 * ENFORCE (Q13; com auth.enabled=false o filtro de token nao corre, I1).
	 */
	public boolean aceitaAtletas(int parmTenantId) {
		Auth auth = securityProperties.getAuth();
		return auth.isEnabled() && auth.isEnforce() && auth.isAuthorizationEnforce();
	}

	/**
	 * Ponto unico (D-B) que decide se o tenant aceita contas STAFF (convite que da STAFF,
	 * ativacao e login). Exige a autenticacao ativa e em ENFORCE: sem token obrigatorio a
	 * restricao do STAFF contornava-se tirando o token. As recusas do STAFF aplicam-se
	 * sempre, por isso nao se exige {@code authorization-mode=ENFORCE}.
	 */
	public boolean aceitaStaff(int parmTenantId) {
		Auth auth = securityProperties.getAuth();
		return auth.isEnabled() && auth.isEnforce();
	}

	private static boolean isPerfilAtleta(String parmPerfil) {
		return isPerfil(parmPerfil, Identidade.PERFIL_ATLETA);
	}

	private static boolean isPerfil(String parmPerfil, String parmEsperado) {
		return parmPerfil != null && parmEsperado.equalsIgnoreCase(parmPerfil.trim());
	}

	/**
	 * Conta ligada a uma ficha de staff (id_staff): exceto ADMIN (D-A) e ATLETA, a ficha tem
	 * de estar ativa e ser do tenant. Uma conta STAFF tem de estar ligada e o tenant tem de
	 * aceitar staff.
	 */
	private boolean isContaStaffValida(String parmPerfil, Integer parmIdStaff, String parmStaffEstado,
			int parmStaffTenant, int parmTenantId) {
		if (isPerfil(parmPerfil, Identidade.PERFIL_STAFF) && (parmIdStaff == null || !aceitaStaff(parmTenantId))) {
			return false;
		}
		if (parmIdStaff != null && !isPerfil(parmPerfil, Identidade.PERFIL_ADMIN) && !isPerfilAtleta(parmPerfil)) {
			return "1".equals(parmStaffEstado) && parmStaffTenant == parmTenantId;
		}
		return true;
	}

	/** Jogador ligado a conta ATLETA: existe, esta ativo, e do tenant da conta e o tenant aceita atletas. */
	private boolean isJogadorAtletaValido(Integer parmIdJogador, String parmJogadorEstado, int parmJogadorTenant,
			int parmTenantId) {
		return parmIdJogador != null && "1".equals(parmJogadorEstado) && parmJogadorTenant == parmTenantId
				&& aceitaAtletas(parmTenantId);
	}

	private static Integer getInteger(ResultSet rs, String parmColuna) throws SQLException {
		int valor = rs.getInt(parmColuna);
		return rs.wasNull() ? null : valor;
	}

	/** Conta para a entrada (palavra-passe ou passkey), sem o where. */
	private static final String SQL_CONTA_ENTRADA = "select uti.id, uti.user, uti.password, uti.nome, uti.perfil, uti.id_jogador,\r\n"
			+ "j.estado jogador_estado, j.tenant_id jogador_tenant_id,\r\n"
			+ "uti.id_staff, s.estado staff_estado, s.tenant_id staff_tenant_id from utilizadores uti\r\n"
			+ "left join jogador j on j.id=uti.id_jogador\r\n"
			+ "left join staff s on s.id=uti.id_staff\r\n";

	public static final String METODO_PALAVRA_PASSE = "PALAVRA_PASSE";
	public static final String METODO_PASSKEY = "PASSKEY";

	public LoginData Dologin(String parmUser, String parmPWD, int parmTenant_id) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					SQL_CONTA_ENTRADA + "where uti.estado='1' and uti.user=? and uti.tenant_id=?");

			preparedStatement.setString(1, parmUser);
			preparedStatement.setInt(2, parmTenant_id);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null || !rs.next()) {
				return null;
			}

			String storedPassword = rs.getString("password");

			// A password deixou de ser comparada em SQL (estava em texto simples
			// na tabela): e validada aqui, aceitando BCrypt (novo formato) e
			// texto simples (formato legado).
			if (!PasswordUtils.matches(parmPWD, storedPassword)) {
				log.info("Dologin | Password invalida para o utilizador: " + parmUser);
				return null;
			}

			LoginData loginData = concluiEntrada(conn, rs, parmTenant_id, parmUser, METODO_PALAVRA_PASSE);

			// MIGRACAO LAZY: se a password ainda estava em texto simples fica
			// encriptada (BCrypt) a partir deste login, sem obrigar a reset (nao toca nas passkeys).
			if (loginData != null && !PasswordUtils.isEncoded(storedPassword)) {
				updatePWD(loginData.getId(), parmPWD);
				log.info("Dologin | Password do utilizador " + parmUser + " migrada para BCrypt.");
			}

			return loginData;

		} catch (SQLException e) {
			log.error("Erro em Dologin: " + e.getMessage(), e);
		}

		return null;
	}

	/** Entrada por passkey (conta ja provada pelo PasskeyHelper): as mesmas regras e o mesmo fim do Dologin (R8). */
	public LoginData entradaPasskey(int parmIdUtilizador, int parmTenant_id) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					SQL_CONTA_ENTRADA + "where uti.estado='1' and uti.id=? and uti.tenant_id=?");
			preparedStatement.setInt(1, parmIdUtilizador);
			preparedStatement.setInt(2, parmTenant_id);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null || !rs.next()) {
				return null;
			}
			return concluiEntrada(conn, rs, parmTenant_id, rs.getString("user"), METODO_PASSKEY);

		} catch (SQLException e) {
			log.error("Erro em entradaPasskey: " + e.getMessage(), e);
		}

		return null;
	}

	/**
	 * Fim comum das entradas (D6): regras de ATLETA/staff e equipas, token, super-utilizador e registo em logins.
	 * {@code null} nas mesmas recusas de sempre.
	 */
	private LoginData concluiEntrada(Connection conn, ResultSet rs, int parmTenant_id, String parmUser,
			String parmMetodo) throws SQLException {
		// A password nunca vai na resposta (R19)
		LoginData loginData = new LoginData(rs.getInt("id"), rs.getString("nome"), rs.getString("user"), null,
				null, rs.getString("perfil"));
		Integer idJogador = null;

		if (isPerfilAtleta(loginData.getPerfil())) {
			idJogador = getInteger(rs, "id_jogador");
			if (!isJogadorAtletaValido(idJogador, rs.getString("jogador_estado"), rs.getInt("jogador_tenant_id"),
					parmTenant_id)) {
				// mesma resposta que credenciais erradas (R8)
				log.info("Dologin | Atleta sem acesso (jogador inativo, de outro tenant ou tenant sem atletas): "
						+ parmUser);
				return null;
			}
			loginData.setIdJogador(idJogador);
		} else {
			if (!isContaStaffValida(loginData.getPerfil(), getInteger(rs, "id_staff"), rs.getString("staff_estado"),
					rs.getInt("staff_tenant_id"), parmTenant_id)) {
				// mesma resposta que credenciais erradas (R7)
				log.info("Dologin | Conta de staff sem acesso (ficha inativa, de outro tenant ou tenant sem staff): "
						+ parmUser);
				return null;
			}
			PreparedStatement psEscaloes = conn.prepareStatement(
					"select ee.id idescalao_epoca, ee.nome desctivoescalao from utilizadores_escalao ue\r\n"
							+ "inner join escalao_epoca ee on ue.id_escalao_epoca=ee.id \r\n"
							+ "inner join epoca e on e.id =ee.id_epoca\r\n"
							+ "inner join escalao e2 on ee.id_escalao =e2.id \r\n"
							+ "where e.estado ='1' and ue.id_utilizador=? order by ee.ordem is null, ee.ordem, ee.id");
			psEscaloes.setInt(1, loginData.getId());
			ResultSet rsEscaloes = psEscaloes.executeQuery();
			while (rsEscaloes.next()) {
				loginData.adicionarEscalaoEpoca(rsEscaloes.getInt("idescalao_epoca"),
						rsEscaloes.getString("desctivoescalao"));
			}
			// sem escalao na epoca ativa: login recusado (regra atual)
			if (loginData.getEscalaoEpoca().isEmpty()) {
				return null;
			}
		}

		loginData.setToken(TokenGenerator.generateToken(new Identidade(loginData.getId(), loginData.getUser(),
				parmTenant_id, loginData.getPerfil(), idJogador)));
		// o user vem da BD, como no token
		loginData.setSuperUtilizador(autorizacaoHelper.isSuperUtilizador(parmTenant_id, loginData.getUser(),
				loginData.getPerfil()));

		registaLogin(conn, loginData.getId(), parmUser, parmTenant_id, parmMetodo);

		return loginData;
	}

	/** Historico de acesso. Com lista de colunas; o metodo (V27) so e escrito na entrada por passkey. */
	private void registaLogin(Connection conn, int parmIdUtilizador, String parmUser, int parmTenant_id,
			String parmMetodo) throws SQLException {
		PreparedStatement preparedStatement2 = conn.prepareStatement(METODO_PASSKEY.equals(parmMetodo)
				? "insert into logins (id_utilizador, data, user, tenant_name, metodo) values (?, now(), ?, ?, 'PASSKEY')"
				: "insert into logins (id_utilizador, data, user, tenant_name) values (?, now(), ?, ?)");

		preparedStatement2.setInt(1, parmIdUtilizador);
		preparedStatement2.setString(2, parmUser);
		// extrai o tenant name
		preparedStatement2.setString(3,
				tenantProperties.getTenant_id().get(String.valueOf(parmTenant_id)).get("name"));
		preparedStatement2.executeUpdate();
	}

	/**
	 * Recarrega da BD a identidade de um utilizador ativo (para o extendSession).
	 * Para ATLETA exige tambem o jogador ativo, do mesmo tenant, e o tenant a aceitar atletas.
	 * Para contas ligadas a uma ficha de staff, as regras de {@link #isContaStaffValida}.
	 *
	 * @return a identidade atualizada, ou {@code null} se a sessao nao puder ser renovada
	 */
	public Identidade carregaIdentidadeAtiva(int parmIdUtilizador) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select uti.id, uti.user, uti.tenant_id, uti.perfil, uti.id_jogador,\r\n"
							+ "j.estado jogador_estado, j.tenant_id jogador_tenant_id,\r\n"
							+ "uti.id_staff, s.estado staff_estado, s.tenant_id staff_tenant_id from utilizadores uti\r\n"
							+ "left join jogador j on j.id=uti.id_jogador\r\n"
							+ "left join staff s on s.id=uti.id_staff\r\n"
							+ "where uti.estado='1' and uti.id=?");
			preparedStatement.setInt(1, parmIdUtilizador);
			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null || !rs.next()) {
				return null;
			}

			int tenantId = rs.getInt("tenant_id");
			String perfil = rs.getString("perfil");
			Integer idJogador = null;
			if (isPerfilAtleta(perfil)) {
				idJogador = getInteger(rs, "id_jogador");
				if (!isJogadorAtletaValido(idJogador, rs.getString("jogador_estado"), rs.getInt("jogador_tenant_id"),
						tenantId)) {
					return null;
				}
			} else if (!isContaStaffValida(perfil, getInteger(rs, "id_staff"), rs.getString("staff_estado"),
					rs.getInt("staff_tenant_id"), tenantId)) {
				return null;
			}
			return new Identidade(rs.getInt("id"), rs.getString("user"), tenantId, perfil, idJogador);

		} catch (SQLException e) {
			log.error("Erro em carregaIdentidadeAtiva: " + e.getMessage(), e);
		}

		return null;
	}

	public UtilizadorParaAtivarData getUtilizadorParaAtivarByCode(String parmCode) {

		
		UtilizadorParaAtivarData utilizadorParaAtivarData = null;
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select *from utilizadores_ativar ua where estado='0' and code=?");

			preparedStatement.setString(1, parmCode);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				utilizadorParaAtivarData = new UtilizadorParaAtivarData(rs.getString("user"), rs.getString("estado"),
						rs.getString("ids_escalao"), rs.getString("nome"), rs.getString("email"),
						rs.getString("perfil"), rs.getString("code"));
				utilizadorParaAtivarData.setTenant_id(rs.getInt("tenant_id"));
				utilizadorParaAtivarData.setId_jogador(getInteger(rs, "id_jogador"));
				utilizadorParaAtivarData.setId_staff(getInteger(rs, "id_staff"));
			}

			return utilizadorParaAtivarData;

		} catch (SQLException e) {
			log.error("Erro ao obter utilizador para ativação por código: " + parmCode, e);
		}

		return null;
	}

	/**
	 * Ativacao de conta por codigo (D6). Do corpo so se usam o {@code code} e a
	 * {@code password}: user, nome, email, perfil, escaloes e jogador vem da linha
	 * pendente (R5, R20).
	 *
	 * @return {@code true} se a conta ficou ativa
	 */
	public boolean createUtilizador(LoginData parmLoginData, int parmTenantID) {

		String password = parmLoginData.getPassword();
		if (parmLoginData.getCode() == null || parmLoginData.getCode().isBlank() || password == null
				|| password.isEmpty()) {
			log.info("createUtilizador | pedido sem codigo ou sem password");
			return false;
		}

		UtilizadorParaAtivarData pendente = getUtilizadorParaAtivarByCode(parmLoginData.getCode());
		if (pendente == null || pendente.getTenant_id() != parmTenantID) {
			log.info("createUtilizador | codigo invalido para o tenant " + parmTenantID);
			return false;
		}

		boolean atleta = isPerfilAtleta(pendente.getPerfil());
		Integer idJogador = atleta ? pendente.getId_jogador() : null;
		Integer idStaff = atleta ? null : pendente.getId_staff();
		String perfil = pendente.getPerfil();
		PreparedStatement preparedStatement = null;

		try (Connection conn = dbUtils.getConnection()) {

			// verifica se já existe e é apenas para ativar.
			preparedStatement = conn.prepareStatement(
					"select id, id_jogador, id_staff, perfil from utilizadores where user=? and tenant_id=?");
			preparedStatement.setString(1, pendente.getUser());
			preparedStatement.setInt(2, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();
			int idExistente = 0;
			Integer idJogadorExistente = null;
			Integer idStaffExistente = null;
			String perfilExistente = null;
			if (rs.next()) {
				idExistente = rs.getInt("id");
				idJogadorExistente = getInteger(rs, "id_jogador");
				idStaffExistente = getInteger(rs, "id_staff");
				perfilExistente = rs.getString("perfil");
			}

			// convite de staff: perfil e equipas calculados agora, nunca do pedido (R4);
			// uma conta ADMIN ligada (pendente do resetPWD) nao depende da ficha (D-A)
			if (idStaff != null && !(idExistente != 0 && isPerfil(perfilExistente, Identidade.PERFIL_ADMIN))) {
				preparedStatement = conn.prepareStatement("select estado from staff where id=? and tenant_id=?");
				preparedStatement.setInt(1, idStaff);
				preparedStatement.setInt(2, parmTenantID);
				rs = preparedStatement.executeQuery();
				if (!rs.next() || !"1".equals(rs.getString("estado"))) {
					log.info("createUtilizador | staff inativo ou de outro tenant: " + idStaff);
					return false;
				}
				// no maximo uma conta por elemento do staff; a propria conta pode ser reativada (resetPWD)
				preparedStatement = conn.prepareStatement("select id from utilizadores where id_staff=?");
				preparedStatement.setInt(1, idStaff);
				rs = preparedStatement.executeQuery();
				if (rs.next() && rs.getInt("id") != idExistente) {
					log.info("createUtilizador | staff ja tem outra conta: " + idStaff);
					return false;
				}
				perfil = perfilCalculado(conn, idStaff, parmTenantID);
				if (perfil == null || (Identidade.PERFIL_STAFF.equals(perfil) && !aceitaStaff(parmTenantID))) {
					log.info("createUtilizador | staff sem equipa na epoca ativa ou tenant sem staff: " + idStaff);
					return false;
				}
			}

			if (atleta) {
				if (idJogador == null || !aceitaAtletas(parmTenantID)) {
					log.info("createUtilizador | convite ATLETA sem jogador ou tenant sem atletas");
					return false;
				}
				preparedStatement = conn.prepareStatement("select estado from jogador where id=? and tenant_id=?");
				preparedStatement.setInt(1, idJogador);
				preparedStatement.setInt(2, parmTenantID);
				rs = preparedStatement.executeQuery();
				if (!rs.next() || !"1".equals(rs.getString("estado"))) {
					log.info("createUtilizador | jogador inativo ou de outro tenant: " + idJogador);
					return false;
				}
				// no maximo uma conta por jogador (R3); a propria conta pode ser reativada (resetPWD)
				preparedStatement = conn.prepareStatement("select id from utilizadores where id_jogador=?");
				preparedStatement.setInt(1, idJogador);
				rs = preparedStatement.executeQuery();
				if (rs.next() && rs.getInt("id") != idExistente) {
					log.info("createUtilizador | jogador ja tem outra conta: " + idJogador);
					return false;
				}
			}
			// uma conta existente so e reativada se estiver ligada ao mesmo jogador e ao mesmo staff (ou a nenhum)
			if (idExistente != 0 && (!java.util.Objects.equals(idJogadorExistente, idJogador)
					|| !java.util.Objects.equals(idStaffExistente, idStaff))) {
				log.info("createUtilizador | conta existente ligada a outro jogador ou staff: " + pendente.getUser());
				return false;
			}

			if (idExistente == 0) {

				ArrayList<Integer> escaloes = new ArrayList<>();
				if (!atleta && idStaff == null && pendente.getIdsescalao() != null) {
					for (String id : pendente.getIdsescalao().split(";")) {
						if (!id.isBlank()) {
							escaloes.add(Integer.parseInt(id.trim()));
						}
					}
				}

				preparedStatement = conn.prepareStatement(
						"insert into utilizadores(nome, user, password, perfil, tenant_id, estado, email, id_jogador, id_staff) values(?, ?, ?, ?, ?, 1, ?, ?, ?)",
						PreparedStatement.RETURN_GENERATED_KEYS);

				preparedStatement.setString(1, pendente.getNome());
				preparedStatement.setString(2, pendente.getUser());
				preparedStatement.setString(3, PasswordUtils.encodeIfNeeded(password));
				preparedStatement.setString(4, perfil);
				preparedStatement.setInt(5, parmTenantID);
				preparedStatement.setString(6, pendente.getEmail());
				preparedStatement.setObject(7, idJogador, java.sql.Types.INTEGER);
				preparedStatement.setObject(8, idStaff, java.sql.Types.INTEGER);
				preparedStatement.executeUpdate();
				rs = preparedStatement.getGeneratedKeys();

				int idNovo = 0;
				if (rs.next()) {
					idNovo = rs.getInt(1);
				}

				// registar os escaloes
				for (Integer idEscalaoEpoca : escaloes) {
					preparedStatement = conn
							.prepareStatement("insert into utilizadores_escalao  values(?, ?)");
					preparedStatement.setInt(1, idNovo);
					preparedStatement.setInt(2, idEscalaoEpoca);

					preparedStatement.executeUpdate();
				}
			} else {
				// redefinicao da palavra-passe (R18): as passkeys da conta deixam de valer
				int removidas = passkeyHelper.removeTodasDaConta(conn, idExistente);
				log.info("LoginHelper | createUtilizador | AUDITORIA | tenant={} conta={} acao=REMOVER_PASSKEYS_REDEFINICAO n={}",
						parmTenantID, idExistente, removidas);
				updatePWD(idExistente, password);
				enableUser(idExistente);
			}
			if (idStaff != null) {
				// equipas e perfil vem do plantel (nao toca em contas ADMIN, D-A)
				recalculaContaStaff(conn, idStaff);
			}

			preparedStatement = conn
					.prepareStatement("update utilizadores_ativar set estado='1' where user=? and tenant_id=? and estado='0'");

			preparedStatement.setString(1, pendente.getUser());
			preparedStatement.setInt(2, parmTenantID);
			preparedStatement.executeUpdate();

			return true;

		} catch (SQLException | NumberFormatException e) {
			log.error("Erro em createUtilizador: " + e.getMessage(), e);
		}

		return false;
	}

	private static final SecureRandom SECURE_RANDOM = new SecureRandom();

	private String generateRandomAlphanumericString() {
		String characters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
		StringBuilder sb = new StringBuilder(30);

		for (int i = 0; i < 30; i++) {
			sb.append(characters.charAt(SECURE_RANDOM.nextInt(characters.length())));
		}

		return sb.toString();
	}

	/** Username ja usado no tenant, numa conta ou num pendente por ativar. */
	private boolean existeUsername(Connection conn, String parmUser, int parmTenantID) throws SQLException {
		PreparedStatement preparedStatement = conn.prepareStatement(
				"select 1 from utilizadores where user=? and tenant_id=? union all "
						+ "select 1 from utilizadores_ativar where estado='0' and user=? and tenant_id=? LIMIT 1");
		preparedStatement.setString(1, parmUser);
		preparedStatement.setInt(2, parmTenantID);
		preparedStatement.setString(3, parmUser);
		preparedStatement.setInt(4, parmTenantID);
		return preparedStatement.executeQuery().next();
	}

	/**
	 * Novo utilizador de staff por ativar (createUtilizador). O jogador nunca vem do
	 * pedido: as contas ATLETA so se criam por {@link #convidarAtleta}.
	 *
	 * @throws ConflitoException se o username ja existir no tenant
	 */
	public String createUtilizadorParaAtivar(UtilizadorParaAtivarData parmUtilizadorData, int parmTenantID) {

		try (Connection conn = dbUtils.getConnection()) {
			if (existeUsername(conn, parmUtilizadorData.getUser(), parmTenantID)) {
				throw new ConflitoException("O utilizador já existe.");
			}
		} catch (SQLException e) {
			log.error("Erro em createUtilizadorParaAtivar: " + e.getMessage(), e);
			return "";
		}

		return inserirUtilizadorParaAtivar(parmUtilizadorData.getUser(), parmUtilizadorData.getIdsescalao(),
				parmUtilizadorData.getNome(), parmUtilizadorData.getEmail(), parmUtilizadorData.getPerfil(),
				parmTenantID, null, null);
	}

	private String inserirUtilizadorParaAtivar(String parmUser, String parmIdsEscalao, String parmNome,
			String parmEmail, String parmPerfil, int parmTenantID, Integer parmIdJogador, Integer parmIdStaff) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"insert into utilizadores_ativar(user, estado, code, ids_escalao, nome, email, perfil, tenant_id, id_jogador, id_staff) values(?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");

			preparedStatement.setString(1, parmUser);
			preparedStatement.setString(2, "0");
			String code = generateRandomAlphanumericString();
			preparedStatement.setString(3, code);
			// ID_escalao
			preparedStatement.setString(4, parmIdsEscalao);

			preparedStatement.setString(5, parmNome);
			preparedStatement.setString(6, parmEmail);
			preparedStatement.setString(7, parmPerfil);
			preparedStatement.setInt(8, parmTenantID);
			preparedStatement.setObject(9, parmIdJogador, java.sql.Types.INTEGER);
			preparedStatement.setObject(10, parmIdStaff, java.sql.Types.INTEGER);

			preparedStatement.executeUpdate();

			return code;

		} catch (SQLException e) {
			log.error("Erro em createUtilizador: " + e.getMessage(), e);
		}

		return "";
	}

	/**
	 * Convite de um atleta (so ADMIN), a partir da ficha do jogador. Cria o pendente
	 * ATLETA ligado ao jogador e envia o email de convite.
	 *
	 * @return o codigo de ativacao
	 * @throws PedidoInvalidoException user ou email vazios, ou email invalido
	 * @throws AcessoNegadoException jogador inexistente ou de outro tenant
	 * @throws ConflitoException jogador inativo, ja com conta ou convite pendente, username
	 *                           ja existente, ou tenant sem atletas
	 */
	public String convidarAtleta(ConviteAtletaData parmConvite, int parmTenantID) {

		String user = parmConvite.getUser() == null ? "" : parmConvite.getUser().trim();
		String email = parmConvite.getEmail() == null ? "" : parmConvite.getEmail().trim();
		if (user.isEmpty() || email.isEmpty()) {
			throw new PedidoInvalidoException("O utilizador e o email são obrigatórios.");
		}
		if (!email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
			throw new PedidoInvalidoException("O email não é válido.");
		}

		String nomeJogador;
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select nome, estado from jogador where id=? and tenant_id=?");
			preparedStatement.setInt(1, parmConvite.getIdJogador());
			preparedStatement.setInt(2, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();
			if (!rs.next()) {
				throw new AcessoNegadoException();
			}
			nomeJogador = rs.getString("nome");
			if (!"1".equals(rs.getString("estado"))) {
				throw new ConflitoException("O jogador está inativo.");
			}
			if (!aceitaAtletas(parmTenantID)) {
				throw new ConflitoException("O clube ainda não aceita contas de atleta.");
			}

			preparedStatement = conn.prepareStatement("select 1 from utilizadores where id_jogador=?");
			preparedStatement.setInt(1, parmConvite.getIdJogador());
			if (preparedStatement.executeQuery().next()) {
				throw new ConflitoException("O jogador já tem conta.");
			}

			preparedStatement = conn
					.prepareStatement("select 1 from utilizadores_ativar where id_jogador=? and estado='0'");
			preparedStatement.setInt(1, parmConvite.getIdJogador());
			if (preparedStatement.executeQuery().next()) {
				throw new ConflitoException("O jogador já tem um convite pendente.");
			}

			if (existeUsername(conn, user, parmTenantID)) {
				throw new ConflitoException("O utilizador já existe.");
			}
		} catch (SQLException e) {
			log.error("Erro em convidarAtleta: " + e.getMessage(), e);
			return "";
		}

		String code = inserirUtilizadorParaAtivar(user, "", nomeJogador, email, Identidade.PERFIL_ATLETA, parmTenantID,
				parmConvite.getIdJogador(), null);
		if (!code.isEmpty() && !enviarEmailConviteAtleta(email, nomeJogador, code, parmTenantID)) {
			log.error("convidarAtleta | Erro ao enviar email de convite para " + email);
		}
		return code;
	}

	/**
	 * Estado do acesso de um jogador: SEM_CONTA, PENDENTE (com o codigo), ATIVA,
	 * DESATIVADA ou AGUARDA_PASSWORD.
	 *
	 * @throws AcessoNegadoException jogador inexistente ou de outro tenant
	 */
	public AcessoAtletaData getAcessoAtleta(int parmIdJogador, int parmTenantID) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select 1 from jogador where id=? and tenant_id=?");
			preparedStatement.setInt(1, parmIdJogador);
			preparedStatement.setInt(2, parmTenantID);
			if (!preparedStatement.executeQuery().next()) {
				throw new AcessoNegadoException();
			}

			preparedStatement = conn.prepareStatement(
					"select id, user, email, estado from utilizadores where id_jogador=? and tenant_id=?");
			preparedStatement.setInt(1, parmIdJogador);
			preparedStatement.setInt(2, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();
			AcessoAtletaData acesso;
			if (rs.next()) {
				acesso = new AcessoAtletaData(estadoConta(rs.getString("estado")), rs.getInt("id"),
						rs.getString("user"), rs.getString("email"), null);
			} else {
				preparedStatement = conn.prepareStatement(
						"select user, email, code from utilizadores_ativar where id_jogador=? and tenant_id=? and estado='0'");
				preparedStatement.setInt(1, parmIdJogador);
				preparedStatement.setInt(2, parmTenantID);
				rs = preparedStatement.executeQuery();
				acesso = rs.next()
						? new AcessoAtletaData("PENDENTE", null, rs.getString("user"), rs.getString("email"),
								rs.getString("code"))
						: new AcessoAtletaData("SEM_CONTA", null, null, null, null);
			}
			acesso.setIdJogador(parmIdJogador);
			return acesso;

		} catch (SQLException e) {
			log.error("Erro em getAcessoAtleta: " + e.getMessage(), e);
		}

		return null;
	}

	/** Estado de acesso de uma conta a partir de utilizadores.estado. */
	private static String estadoConta(String parmEstadoUtilizador) {
		switch (String.valueOf(parmEstadoUtilizador)) {
		case "1":
			return "ATIVA";
		case "2":
			return "AGUARDA_PASSWORD";
		default:
			return "DESATIVADA";
		}
	}

	/**
	 * Lista da pagina Administracao > Atletas: todos os jogadores do tenant (ativos e
	 * inativos), com o estado de acesso, as equipas da epoca ativa e as sugestoes de
	 * duplicado (mesmo criterio da importacao: licenca, NIF, ou data de nascimento + nome).
	 */
	public ArrayList<FichaAtletaAdminData> getAtletasAdmin(int parmTenantID) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select j.id id_jogador, j.nome, j.nome_completo, j.data_nascimento, j.nif, j.licença licenca, "
							+ "j.estado j_estado, ju.id_principal, jp.nome nome_principal, "
							+ "u.id id_utilizador, u.user u_user, u.email u_email, u.estado u_estado, "
							+ "ua.user ua_user, ua.email ua_email, ua.code ua_code "
							+ "from jogador j "
							+ "left join jogador_unificacao ju on ju.id_secundario=j.id "
							+ "left join jogador jp on jp.id=ju.id_principal "
							+ "left join utilizadores u on u.id_jogador=j.id and u.tenant_id=j.tenant_id "
							+ "left join utilizadores_ativar ua on ua.id_jogador=j.id and ua.tenant_id=j.tenant_id and ua.estado='0' "
							+ "where j.tenant_id=? order by j.nome");
			preparedStatement.setInt(1, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();

			LinkedHashMap<Integer, FichaAtletaAdminData> porJogador = new LinkedHashMap<>();
			while (rs.next()) {
				int idJogador = rs.getInt("id_jogador");
				if (porJogador.containsKey(idJogador)) {
					continue;
				}
				FichaAtletaAdminData ficha = new FichaAtletaAdminData();
				preencheAcesso(rs, ficha);
				ficha.setIdJogador(idJogador);
				ficha.nome = rs.getString("nome");
				ficha.nomeCompleto = rs.getString("nome_completo");
				ficha.dataNascimento = rs.getInt("data_nascimento");
				ficha.nif = rs.getInt("nif");
				ficha.licenca = rs.getInt("licenca");
				ficha.estadoFicha = "1".equals(rs.getString("j_estado")) ? "1" : "0";
				ficha.idUnificadoEm = getInteger(rs, "id_principal");
				ficha.nomeUnificadoEm = rs.getString("nome_principal");
				porJogador.put(idJogador, ficha);
			}

			preparedStatement = conn.prepareStatement("select distinct eej.id_jogador, eej.id_escalao_epoca "
					+ "from escalao_epoca_jogador eej "
					+ "inner join escalao_epoca ee on ee.id=eej.id_escalao_epoca "
					+ "inner join epoca e on e.id=ee.id_epoca where e.tenant_id=? and e.estado='1'");
			preparedStatement.setInt(1, parmTenantID);
			rs = preparedStatement.executeQuery();
			while (rs.next()) {
				FichaAtletaAdminData ficha = porJogador.get(rs.getInt("id_jogador"));
				if (ficha != null) {
					ficha.equipas.add(rs.getInt("id_escalao_epoca"));
				}
			}

			marcaDuplicados(porJogador.values());
			return new ArrayList<>(porJogador.values());

		} catch (SQLException e) {
			log.error("Erro em getAtletasAdmin: " + e.getMessage(), e);
		}

		return null;
	}

	/** Sugestoes de duplicado (D-J): mesma licenca, mesmo NIF, ou mesma data + nome normalizado. Ignora unificados. */
	static void marcaDuplicados(Collection<FichaAtletaAdminData> parmFichas) {
		Map<String, ArrayList<FichaAtletaAdminData>> grupos = new LinkedHashMap<>();
		for (FichaAtletaAdminData f : parmFichas) {
			if (f.idUnificadoEm != null) {
				continue;
			}
			if (f.licenca != 0) {
				grupos.computeIfAbsent("L" + f.licenca, k -> new ArrayList<>()).add(f);
			}
			if (f.nif != 0) {
				grupos.computeIfAbsent("N" + f.nif, k -> new ArrayList<>()).add(f);
			}
			String nome = CampoImportacao.normalizaNome(f.nome);
			if (f.dataNascimento != 0 && nome != null && !nome.isEmpty()) {
				grupos.computeIfAbsent("D" + f.dataNascimento + "|" + nome, k -> new ArrayList<>()).add(f);
			}
		}
		for (ArrayList<FichaAtletaAdminData> grupo : grupos.values()) {
			for (FichaAtletaAdminData a : grupo) {
				for (FichaAtletaAdminData b : grupo) {
					if (a != b && !a.duplicados.contains(b.getIdJogador())) {
						a.duplicados.add(b.getIdJogador());
					}
				}
			}
		}
	}

	/** Estado de acesso de uma linha com as colunas id_utilizador, u_*, ua_* (getAcessoAtletas e getAtletasAdmin). */
	private static void preencheAcesso(ResultSet rs, AcessoAtletaData acesso) throws SQLException {
		Integer idUtilizador = getInteger(rs, "id_utilizador");
		if (idUtilizador != null) {
			acesso.setEstado(estadoConta(rs.getString("u_estado")));
			acesso.setIdUtilizador(idUtilizador);
			acesso.setUser(rs.getString("u_user"));
			acesso.setEmail(rs.getString("u_email"));
		} else if (rs.getString("ua_user") != null) {
			acesso.setEstado("PENDENTE");
			acesso.setUser(rs.getString("ua_user"));
			acesso.setEmail(rs.getString("ua_email"));
			acesso.setCode(rs.getString("ua_code"));
		} else {
			acesso.setEstado("SEM_CONTA");
		}
	}

	/**
	 * Estado do acesso de todos os jogadores ativos do tenant (mesma regra de
	 * {@link #getAcessoAtleta}), numa so query.
	 */
	public ArrayList<AcessoAtletaData> getAcessoAtletas(int parmTenantID) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select j.id id_jogador, u.id id_utilizador, u.user u_user, u.email u_email, u.estado u_estado,\r\n"
							+ "ua.user ua_user, ua.email ua_email, ua.code ua_code\r\n"
							+ "from jogador j\r\n"
							+ "left join utilizadores u on u.id_jogador=j.id and u.tenant_id=j.tenant_id\r\n"
							+ "left join utilizadores_ativar ua on ua.id_jogador=j.id and ua.tenant_id=j.tenant_id and ua.estado='0'\r\n"
							+ "where j.tenant_id=? and j.estado='1'");
			preparedStatement.setInt(1, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();

			// pendentes repetidos dao varias linhas por jogador: a primeira chega
			java.util.LinkedHashMap<Integer, AcessoAtletaData> porJogador = new java.util.LinkedHashMap<>();
			while (rs.next()) {
				int idJogador = rs.getInt("id_jogador");
				if (porJogador.containsKey(idJogador)) {
					continue;
				}
				AcessoAtletaData acesso = new AcessoAtletaData();
				preencheAcesso(rs, acesso);
				acesso.setIdJogador(idJogador);
				porJogador.put(idJogador, acesso);
			}
			return new ArrayList<>(porJogador.values());

		} catch (SQLException e) {
			log.error("Erro em getAcessoAtletas: " + e.getMessage(), e);
		}

		return null;
	}

	/**
	 * Perfil de uma conta de staff a partir das funcoes nas equipas da epoca ativa do
	 * tenant (Q2, Q14): TREINADOR se tiver Treinador ou T-adjunto numa equipa, STAFF nos
	 * outros casos.
	 *
	 * @return o perfil, ou {@code null} se o elemento nao estiver em nenhuma equipa da epoca ativa
	 */
	private String perfilCalculado(Connection conn, int parmIdStaff, int parmTenantID) throws SQLException {
		PreparedStatement preparedStatement = conn.prepareStatement("select ees.tipo from escalao_epoca_staff ees "
				+ "inner join escalao_epoca ee on ee.id=ees.id_escalao_epoca "
				+ "inner join epoca e on e.id=ee.id_epoca "
				+ "where ees.id_staff=? and e.estado='1' and e.tenant_id=?");
		preparedStatement.setInt(1, parmIdStaff);
		preparedStatement.setInt(2, parmTenantID);
		ResultSet rs = preparedStatement.executeQuery();
		ArrayList<String> tipos = new ArrayList<>();
		while (rs.next()) {
			tipos.add(rs.getString("tipo"));
		}
		return perfilDasFuncoes(tipos);
	}

	/** TREINADOR se alguma funcao for Treinador ou T-adjunto, STAFF nos outros casos, null sem funcoes. */
	private static String perfilDasFuncoes(Collection<String> parmTipos) {
		String perfil = null;
		for (String tipo : parmTipos) {
			String funcao = CampoImportacao.funcao(tipo);
			if ("Treinador".equals(funcao) || "T-adjunto".equals(funcao)) {
				return Identidade.PERFIL_TREINADOR;
			}
			perfil = Identidade.PERFIL_STAFF;
		}
		return perfil;
	}

	/**
	 * Fichas de staff ativas do tenant sem conta e sem convite pendente, com as funcoes na
	 * epoca ativa e o perfil que a conta teria (null sem equipa na epoca ativa).
	 */
	public ArrayList<AssociacaoStaffData> getFichasStaffAssociaveis(int parmTenantID) {
		ArrayList<AssociacaoStaffData> lista = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement ps = conn.prepareStatement("select s.id, "
					+ "case when s.id_jogador <> '0' and j.id is not null then j.nome else s.nome end nome, "
					+ "case when s.id_jogador <> '0' and j.id is not null then j.email else s.email end email "
					+ "from staff s left join jogador j on j.id=s.id_jogador "
					+ "where s.tenant_id=? and s.estado='1' "
					+ "and not exists (select 1 from utilizadores u where u.id_staff=s.id) "
					+ "and not exists (select 1 from utilizadores_ativar ua where ua.id_staff=s.id and ua.estado='0') "
					+ "order by 2");
			ps.setInt(1, parmTenantID);
			ResultSet rs = ps.executeQuery();
			Map<Integer, AssociacaoStaffData> porId = new LinkedHashMap<>();
			while (rs.next()) {
				AssociacaoStaffData d = new AssociacaoStaffData();
				d.idStaff = rs.getInt("id");
				d.nomeStaff = rs.getString("nome");
				d.emailStaff = rs.getString("email");
				porId.put(d.idStaff, d);
			}

			ps = conn.prepareStatement("select ees.id_staff, ees.tipo from escalao_epoca_staff ees "
					+ "inner join escalao_epoca ee on ee.id=ees.id_escalao_epoca "
					+ "inner join epoca e on e.id=ee.id_epoca where e.estado='1' and e.tenant_id=?");
			ps.setInt(1, parmTenantID);
			rs = ps.executeQuery();
			Map<Integer, ArrayList<String>> tipos = new LinkedHashMap<>();
			while (rs.next()) {
				tipos.computeIfAbsent(rs.getInt("id_staff"), k -> new ArrayList<>()).add(rs.getString("tipo"));
			}
			for (AssociacaoStaffData d : porId.values()) {
				ArrayList<String> t = tipos.getOrDefault(d.idStaff, new ArrayList<>());
				d.funcoes = funcoesTexto(t);
				d.perfilDepois = perfilDasFuncoes(t);
				lista.add(d);
			}
		} catch (SQLException e) {
			log.error("Erro em getFichasStaffAssociaveis: " + e.getMessage(), e);
		}
		return lista;
	}

	private static String funcoesTexto(Collection<String> parmTipos) {
		LinkedHashSet<String> funcoes = new LinkedHashSet<>();
		for (String tipo : parmTipos) {
			String funcao = CampoImportacao.funcao(tipo);
			funcoes.add(funcao != null ? funcao : tipo);
		}
		return String.join(", ", funcoes);
	}

	private static final String SQL_EQUIPAS = "select distinct es.nome, e.descritivo, e.anoinicio from %s x "
			+ "inner join escalao_epoca ee on ee.id=x.id_escalao_epoca inner join escalao es on es.id=ee.id_escalao "
			+ "inner join epoca e on e.id=ee.id_epoca where x.%s=? order by e.anoinicio desc, es.nome";

	private static ArrayList<String> equipas(Connection conn, String parmTabela, String parmColuna, int parmId)
			throws SQLException {
		PreparedStatement ps = conn.prepareStatement(String.format(SQL_EQUIPAS, parmTabela, parmColuna));
		ps.setInt(1, parmId);
		ResultSet rs = ps.executeQuery();
		ArrayList<String> lista = new ArrayList<>();
		while (rs.next()) {
			lista.add(rs.getString("nome") + " (" + rs.getString("descritivo") + ")");
		}
		return lista;
	}

	/**
	 * Validacoes da associacao conta -> ficha de staff (partilhadas pela pre-visualizacao e
	 * pela associacao) e o que vai acontecer a conta.
	 *
	 * @throws AcessoNegadoException ficha ou conta inexistente ou de outro tenant
	 * @throws ConflitoException as recusas de R15
	 */
	private AssociacaoStaffData validaAssociacao(Connection conn, int parmIdStaff, int parmIdUtilizador,
			int parmTenantID) throws SQLException {
		PreparedStatement ps = conn.prepareStatement(
				"select case when s.id_jogador <> '0' and j.id is not null then j.nome else s.nome end nome, s.estado "
						+ "from staff s left join jogador j on j.id=s.id_jogador where s.id=? and s.tenant_id=?");
		ps.setInt(1, parmIdStaff);
		ps.setInt(2, parmTenantID);
		ResultSet rs = ps.executeQuery();
		if (!rs.next()) {
			throw new AcessoNegadoException();
		}
		AssociacaoStaffData d = new AssociacaoStaffData();
		d.idStaff = parmIdStaff;
		d.idUtilizador = parmIdUtilizador;
		d.nomeStaff = rs.getString("nome");
		String estadoStaff = rs.getString("estado");

		ps = conn.prepareStatement("select perfil, id_staff, id_jogador from utilizadores "
				+ "where id=? and tenant_id=? and estado in ('0','1','2')");
		ps.setInt(1, parmIdUtilizador);
		ps.setInt(2, parmTenantID);
		rs = ps.executeQuery();
		if (!rs.next()) {
			throw new AcessoNegadoException();
		}
		String perfil = rs.getString("perfil");
		Integer idStaffConta = getInteger(rs, "id_staff");
		Integer idJogadorConta = getInteger(rs, "id_jogador");

		if (!"1".equals(estadoStaff)) {
			throw new ConflitoException("O elemento do staff está inativo.");
		}
		boolean admin = isPerfil(perfil, Identidade.PERFIL_ADMIN);
		String perfilNovo = perfilCalculado(conn, parmIdStaff, parmTenantID);
		if (perfilNovo == null && !admin) {
			throw new ConflitoException("O elemento do staff não está em nenhuma equipa da época atual.");
		}
		ps = conn.prepareStatement("select 1 from utilizadores where id_staff=?");
		ps.setInt(1, parmIdStaff);
		if (ps.executeQuery().next()) {
			throw new ConflitoException("O elemento do staff já tem conta.");
		}
		ps = conn.prepareStatement("select 1 from utilizadores_ativar where id_staff=? and estado='0'");
		ps.setInt(1, parmIdStaff);
		if (ps.executeQuery().next()) {
			throw new ConflitoException(
					"O elemento do staff já tem um convite pendente. Cancele o convite antes de associar uma conta.");
		}
		if (idStaffConta != null) {
			throw new ConflitoException("A conta já está associada a outro elemento do staff.");
		}
		if (isPerfilAtleta(perfil) || idJogadorConta != null) {
			throw new ConflitoException("Uma conta de atleta não pode ser associada a uma ficha de staff.");
		}
		if (!admin && Identidade.PERFIL_STAFF.equals(perfilNovo) && !aceitaStaff(parmTenantID)) {
			throw new ConflitoException("O clube ainda não aceita contas de staff.");
		}

		d.perfilAntes = perfil;
		d.perfilDepois = admin ? perfil : perfilNovo;
		d.equipasAntes = equipas(conn, "utilizadores_escalao", "id_utilizador", parmIdUtilizador);
		d.equipasDepois = admin ? d.equipasAntes : equipas(conn, "escalao_epoca_staff", "id_staff", parmIdStaff);
		return d;
	}

	/** Pre-visualizacao da associacao: as mesmas validacoes, sem escrever nada. */
	public AssociacaoStaffData previewAssociarContaStaff(int parmIdStaff, int parmIdUtilizador, int parmTenantID) {
		try (Connection conn = dbUtils.getConnection()) {
			return validaAssociacao(conn, parmIdStaff, parmIdUtilizador, parmTenantID);
		} catch (SQLException e) {
			log.error("Erro em previewAssociarContaStaff: " + e.getMessage(), e);
			return null;
		}
	}

	/**
	 * Associa uma conta existente a uma ficha de staff, numa so transacao: liga a conta, os
	 * pendentes de reset da conta acompanham a ligacao (D-L) e recalcula perfil e equipas
	 * (nao mexe em ADMIN). Password, user, email e estado nao mudam.
	 */
	public AssociacaoStaffData associarContaStaff(int parmIdStaff, int parmIdUtilizador, int parmTenantID) {
		try (Connection conn = dbUtils.getConnection()) {
			conn.setAutoCommit(false);
			try {
				AssociacaoStaffData d = validaAssociacao(conn, parmIdStaff, parmIdUtilizador, parmTenantID);

				PreparedStatement ps = conn.prepareStatement("update utilizadores set id_staff=? "
						+ "where id=? and tenant_id=? and id_staff is null and id_jogador is null");
				ps.setInt(1, parmIdStaff);
				ps.setInt(2, parmIdUtilizador);
				ps.setInt(3, parmTenantID);
				if (ps.executeUpdate() == 0) {
					throw new ConflitoException("A conta já está associada a outro elemento do staff.");
				}

				ps = conn.prepareStatement("update utilizadores_ativar set id_staff=? where tenant_id=? and estado='0' "
						+ "and user=(select user from utilizadores where id=?)");
				ps.setInt(1, parmIdStaff);
				ps.setInt(2, parmTenantID);
				ps.setInt(3, parmIdUtilizador);
				ps.executeUpdate();

				recalculaContaStaff(conn, parmIdStaff);

				ps = conn.prepareStatement("select perfil from utilizadores where id=?");
				ps.setInt(1, parmIdUtilizador);
				ResultSet rs = ps.executeQuery();
				if (rs.next()) {
					d.perfilDepois = rs.getString("perfil");
				}
				d.equipasDepois = equipas(conn, "utilizadores_escalao", "id_utilizador", parmIdUtilizador);
				conn.commit();
				return d;
			} catch (SQLException | RuntimeException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}
		} catch (SQLException e) {
			// UNIQUE de utilizadores.id_staff: outra conta foi associada a ficha entretanto
			if (e.getSQLState() != null && e.getSQLState().startsWith("23")) {
				throw new ConflitoException("O elemento do staff já tem conta.");
			}
			log.error("Erro em associarContaStaff: " + e.getMessage(), e);
			return null;
		}
	}

	/**
	 * Desliga a conta da ficha de staff: STAFF passa a UTILIZADOR, TREINADOR e ADMIN mantem o
	 * perfil, as equipas ficam. Os pendentes de reset da conta deixam de apontar a ficha (D-L).
	 */
	public AssociacaoStaffData desassociarContaStaff(int parmIdUtilizador, int parmTenantID) {
		try (Connection conn = dbUtils.getConnection()) {
			conn.setAutoCommit(false);
			try {
				PreparedStatement ps = conn.prepareStatement(
						"select user, perfil, id_staff from utilizadores where id=? and tenant_id=?");
				ps.setInt(1, parmIdUtilizador);
				ps.setInt(2, parmTenantID);
				ResultSet rs = ps.executeQuery();
				if (!rs.next()) {
					throw new AcessoNegadoException();
				}
				String user = rs.getString("user");
				Integer idStaff = getInteger(rs, "id_staff");
				if (idStaff == null) {
					throw new ConflitoException("A conta não está associada a nenhum elemento do staff.");
				}
				AssociacaoStaffData d = new AssociacaoStaffData();
				d.idStaff = idStaff;
				d.idUtilizador = parmIdUtilizador;
				d.perfilAntes = rs.getString("perfil");
				d.perfilDepois = isPerfil(d.perfilAntes, Identidade.PERFIL_STAFF) ? "UTILIZADOR" : d.perfilAntes;

				ps = conn.prepareStatement("update utilizadores set id_staff=NULL, "
						+ "perfil=case when perfil='STAFF' then 'UTILIZADOR' else perfil end where id=? and id_staff=?");
				ps.setInt(1, parmIdUtilizador);
				ps.setInt(2, idStaff);
				if (ps.executeUpdate() == 0) {
					throw new ConflitoException("A conta não está associada a nenhum elemento do staff.");
				}

				ps = conn.prepareStatement(
						"update utilizadores_ativar set id_staff=NULL where user=? and tenant_id=? and estado='0'");
				ps.setString(1, user);
				ps.setInt(2, parmTenantID);
				ps.executeUpdate();

				d.equipasAntes = equipas(conn, "utilizadores_escalao", "id_utilizador", parmIdUtilizador);
				d.equipasDepois = d.equipasAntes;
				conn.commit();
				return d;
			} catch (SQLException | RuntimeException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}
		} catch (SQLException e) {
			log.error("Erro em desassociarContaStaff: " + e.getMessage(), e);
			return null;
		}
	}

	/**
	 * Recalcula a conta ligada ao elemento do staff (Q10): as equipas passam a ser as do
	 * plantel (todas as epocas) e o perfil o calculado. Nao faz nada sem conta ou com uma
	 * conta ADMIN (D-A). Usa a ligacao recebida, sem commit proprio (corre tambem dentro da
	 * transacao da importacao).
	 */
	public void recalculaContaStaff(Connection conn, int parmIdStaff) throws SQLException {
		PreparedStatement preparedStatement = conn
				.prepareStatement("select id, perfil, tenant_id from utilizadores where id_staff=?");
		preparedStatement.setInt(1, parmIdStaff);
		ResultSet rs = preparedStatement.executeQuery();
		if (!rs.next() || isPerfil(rs.getString("perfil"), Identidade.PERFIL_ADMIN)) {
			return;
		}
		int idUtilizador = rs.getInt("id");
		int tenantId = rs.getInt("tenant_id");

		preparedStatement = conn.prepareStatement("delete from utilizadores_escalao where id_utilizador=?");
		preparedStatement.setInt(1, idUtilizador);
		preparedStatement.executeUpdate();

		preparedStatement = conn.prepareStatement("insert into utilizadores_escalao (id_utilizador, id_escalao_epoca) "
				+ "select distinct ?, id_escalao_epoca from escalao_epoca_staff where id_staff=?");
		preparedStatement.setInt(1, idUtilizador);
		preparedStatement.setInt(2, parmIdStaff);
		preparedStatement.executeUpdate();

		String perfil = perfilCalculado(conn, parmIdStaff, tenantId);
		if (perfil != null) {
			preparedStatement = conn
					.prepareStatement("update utilizadores set perfil=? where id=? and perfil<>'ADMIN'");
			preparedStatement.setString(1, perfil);
			preparedStatement.setInt(2, idUtilizador);
			preparedStatement.executeUpdate();
		}
	}

	/**
	 * {@link #recalculaContaStaff(Connection, int)} numa ligacao e transacao proprias. Uma
	 * falha fica so no log (com o staff, para o ADMIN repetir).
	 *
	 * @return {@code true} se o recalculo terminou sem erro
	 */
	public boolean recalculaContaStaff(int parmIdStaff) {
		try (Connection conn = dbUtils.getConnection()) {
			conn.setAutoCommit(false);
			try {
				recalculaContaStaff(conn, parmIdStaff);
				conn.commit();
				return true;
			} catch (SQLException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}
		} catch (SQLException e) {
			log.error("recalculaContaStaff | Erro ao recalcular a conta do staff " + parmIdStaff + ": " + e.getMessage(),
					e);
			return false;
		}
	}

	/** Recalcula todas as contas ligadas a staff do tenant (mudanca de epoca ativa). */
	public void recalculaContasStaff(int parmTenantID) {
		ArrayList<Integer> idsStaff = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select id_staff from utilizadores where id_staff is not null and tenant_id=?");
			preparedStatement.setInt(1, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();
			while (rs.next()) {
				idsStaff.add(rs.getInt("id_staff"));
			}
		} catch (SQLException e) {
			log.error("recalculaContasStaff | Erro ao ler as contas de staff do tenant " + parmTenantID + ": "
					+ e.getMessage(), e);
			return;
		}
		for (Integer idStaff : idsStaff) {
			recalculaContaStaff(idStaff);
		}
	}

	/**
	 * Convite de um elemento do staff (so ADMIN), a partir da ficha do staff. Cria o
	 * pendente ligado ao staff, com o perfil calculado nesse momento (so informativo: a
	 * ativacao volta a calcular), e envia o email de convite.
	 *
	 * @return o codigo de ativacao
	 * @throws PedidoInvalidoException user ou email vazios, user com espacos ou com mais de 20
	 *                                 caracteres, email invalido ou com mais de 100
	 * @throws AcessoNegadoException staff inexistente ou de outro tenant
	 * @throws ConflitoException staff inativo, sem equipa na epoca ativa, ja com conta ou
	 *                           convite pendente, username ja existente, ou tenant sem staff
	 */
	public String convidarStaff(ConviteStaffData parmConvite, int parmTenantID) {

		String user = parmConvite.getUser() == null ? "" : parmConvite.getUser().trim();
		String email = parmConvite.getEmail() == null ? "" : parmConvite.getEmail().trim();
		if (user.isEmpty() || email.isEmpty()) {
			throw new PedidoInvalidoException("O utilizador e o email são obrigatórios.");
		}
		if (user.length() > 20 || user.matches(".*\\s.*")) {
			throw new PedidoInvalidoException("O utilizador não pode ter espaços nem mais de 20 caracteres.");
		}
		// utilizadores_ativar.email e varchar(100)
		if (email.length() > 100 || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
			throw new PedidoInvalidoException("O email não é válido.");
		}

		String nomeStaff;
		String perfil;
		try (Connection conn = dbUtils.getConnection()) {
			// o nome e o do jogador quando o staff e um jogador (como em getEquipaIDLight)
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select case when s.id_jogador <> '0' and j.id is not null then j.nome else s.nome end nome, s.estado "
							+ "from staff s left join jogador j on j.id=s.id_jogador where s.id=? and s.tenant_id=?");
			preparedStatement.setInt(1, parmConvite.getIdStaff());
			preparedStatement.setInt(2, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();
			if (!rs.next()) {
				throw new AcessoNegadoException();
			}
			nomeStaff = rs.getString("nome");
			if (!"1".equals(rs.getString("estado"))) {
				throw new ConflitoException("O elemento do staff está inativo.");
			}

			perfil = perfilCalculado(conn, parmConvite.getIdStaff(), parmTenantID);
			if (perfil == null) {
				throw new ConflitoException("O elemento do staff não está em nenhuma equipa da época atual.");
			}

			preparedStatement = conn.prepareStatement("select 1 from utilizadores where id_staff=?");
			preparedStatement.setInt(1, parmConvite.getIdStaff());
			if (preparedStatement.executeQuery().next()) {
				throw new ConflitoException("O elemento do staff já tem conta.");
			}

			preparedStatement = conn
					.prepareStatement("select 1 from utilizadores_ativar where id_staff=? and estado='0'");
			preparedStatement.setInt(1, parmConvite.getIdStaff());
			if (preparedStatement.executeQuery().next()) {
				throw new ConflitoException("O elemento do staff já tem um convite pendente.");
			}

			if (existeUsername(conn, user, parmTenantID)) {
				throw new ConflitoException("O utilizador já existe.");
			}

			if (Identidade.PERFIL_STAFF.equals(perfil) && !aceitaStaff(parmTenantID)) {
				throw new ConflitoException("O clube ainda não aceita contas de staff.");
			}
		} catch (SQLException e) {
			log.error("Erro em convidarStaff: " + e.getMessage(), e);
			return "";
		}

		String code = inserirUtilizadorParaAtivar(user, "", nomeStaff, email, perfil, parmTenantID, null,
				parmConvite.getIdStaff());
		if (!code.isEmpty() && !enviarEmailConviteStaff(email, nomeStaff, code, parmTenantID)) {
			log.error("convidarStaff | Erro ao enviar email de convite do staff " + parmConvite.getIdStaff());
		}
		return code;
	}

	/** temContaAtleta: o staff e um jogador (id_jogador<>0) e esse jogador ja tem conta. */
	private static final String SQL_TEM_CONTA_ATLETA = "(s.id_jogador <> '0' and exists "
			+ "(select 1 from utilizadores u2 where u2.id_jogador = s.id_jogador)) tem_conta_atleta";

	/**
	 * Estado do acesso de um elemento do staff: SEM_CONTA, PENDENTE (com o codigo), ATIVA,
	 * DESATIVADA ou AGUARDA_PASSWORD, com o perfil da conta (ou do pendente).
	 *
	 * @throws AcessoNegadoException staff inexistente ou de outro tenant
	 */
	public AcessoAtletaData getAcessoStaff(int parmIdStaff, int parmTenantID) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select " + SQL_TEM_CONTA_ATLETA + " from staff s where s.id=? and s.tenant_id=?");
			preparedStatement.setInt(1, parmIdStaff);
			preparedStatement.setInt(2, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();
			if (!rs.next()) {
				throw new AcessoNegadoException();
			}
			boolean temContaAtleta = rs.getBoolean("tem_conta_atleta");

			preparedStatement = conn.prepareStatement(
					"select id, user, email, estado, perfil from utilizadores where id_staff=? and tenant_id=?");
			preparedStatement.setInt(1, parmIdStaff);
			preparedStatement.setInt(2, parmTenantID);
			rs = preparedStatement.executeQuery();
			AcessoAtletaData acesso;
			if (rs.next()) {
				acesso = new AcessoAtletaData(estadoConta(rs.getString("estado")), rs.getInt("id"),
						rs.getString("user"), rs.getString("email"), null);
				acesso.setPerfil(rs.getString("perfil"));
			} else {
				preparedStatement = conn.prepareStatement(
						"select user, email, code, perfil from utilizadores_ativar where id_staff=? and tenant_id=? and estado='0'");
				preparedStatement.setInt(1, parmIdStaff);
				preparedStatement.setInt(2, parmTenantID);
				rs = preparedStatement.executeQuery();
				if (rs.next()) {
					acesso = new AcessoAtletaData("PENDENTE", null, rs.getString("user"), rs.getString("email"),
							rs.getString("code"));
					acesso.setPerfil(rs.getString("perfil"));
				} else {
					acesso = new AcessoAtletaData("SEM_CONTA", null, null, null, null);
				}
			}
			acesso.setIdStaff(parmIdStaff);
			acesso.setTemContaAtleta(temContaAtleta);
			return acesso;

		} catch (SQLException e) {
			log.error("Erro em getAcessoStaff: " + e.getMessage(), e);
		}

		return null;
	}

	/**
	 * Estado do acesso de todos os elementos do staff ativos do tenant (mesma regra de
	 * {@link #getAcessoStaff}), numa so query.
	 */
	public ArrayList<AcessoAtletaData> getAcessoStaffs(int parmTenantID) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select s.id id_staff, u.id id_utilizador, u.user u_user, u.email u_email, u.estado u_estado,\r\n"
							+ "u.perfil u_perfil, ua.user ua_user, ua.email ua_email, ua.code ua_code, ua.perfil ua_perfil,\r\n"
							+ SQL_TEM_CONTA_ATLETA + "\r\n"
							+ "from staff s\r\n"
							+ "left join utilizadores u on u.id_staff=s.id and u.tenant_id=s.tenant_id\r\n"
							+ "left join utilizadores_ativar ua on ua.id_staff=s.id and ua.tenant_id=s.tenant_id and ua.estado='0'\r\n"
							+ "where s.tenant_id=? and s.estado='1'");
			preparedStatement.setInt(1, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();

			// pendentes repetidos dao varias linhas por staff: a primeira chega
			java.util.LinkedHashMap<Integer, AcessoAtletaData> porStaff = new java.util.LinkedHashMap<>();
			while (rs.next()) {
				int idStaff = rs.getInt("id_staff");
				if (porStaff.containsKey(idStaff)) {
					continue;
				}
				AcessoAtletaData acesso;
				Integer idUtilizador = getInteger(rs, "id_utilizador");
				if (idUtilizador != null) {
					acesso = new AcessoAtletaData(estadoConta(rs.getString("u_estado")), idUtilizador,
							rs.getString("u_user"), rs.getString("u_email"), null);
					acesso.setPerfil(rs.getString("u_perfil"));
				} else if (rs.getString("ua_user") != null) {
					acesso = new AcessoAtletaData("PENDENTE", null, rs.getString("ua_user"), rs.getString("ua_email"),
							rs.getString("ua_code"));
					acesso.setPerfil(rs.getString("ua_perfil"));
				} else {
					acesso = new AcessoAtletaData("SEM_CONTA", null, null, null, null);
				}
				acesso.setIdStaff(idStaff);
				acesso.setTemContaAtleta(rs.getBoolean("tem_conta_atleta"));
				porStaff.put(idStaff, acesso);
			}
			return new ArrayList<>(porStaff.values());

		} catch (SQLException e) {
			log.error("Erro em getAcessoStaffs: " + e.getMessage(), e);
		}

		return null;
	}

	/**
	 * Cancela os convites pendentes do user no tenant. utilizadores_ativar.estado:
	 * '0' pendente, '1' ativado, '2' cancelado (Q5: marca, sem DELETE).
	 *
	 * @throws PedidoInvalidoException user vazio
	 * @throws ConflitoException nenhum convite pendente
	 */
	public boolean cancelarConvite(String parmUser, int parmTenantID) {

		if (parmUser == null || parmUser.trim().isEmpty()) {
			throw new PedidoInvalidoException("O utilizador é obrigatório.");
		}

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"update utilizadores_ativar set estado='2' where user=? and tenant_id=? and estado='0'");
			preparedStatement.setString(1, parmUser);
			preparedStatement.setInt(2, parmTenantID);
			if (preparedStatement.executeUpdate() == 0) {
				throw new ConflitoException("O convite já não está pendente.");
			}
			return true;

		} catch (SQLException e) {
			log.error("Erro em cancelarConvite: " + e.getMessage(), e);
		}

		return false;
	}

	/** Codigo pendente do utilizador no tenant. */
	public String getCodebyUser(String parmUser, int parmTenantID) {

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select code from utilizadores_ativar ua where estado='0' and user=? and tenant_id=?");
			preparedStatement.setString(1, parmUser);
			preparedStatement.setInt(2, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();

			String code = null;
			while (rs.next()) {
				code = rs.getString("code");
			}
			return code;

		} catch (SQLException e) {
			log.error("Erro em getCodebyUser: " + e.getMessage(), e);
		}

		return null;
	}

	public ArrayList<UtilizadorData> getAllUser(int parmTenantID) {

		
		UtilizadorData utilizadorData = null;
		ArrayList<UtilizadorData> utilizadores = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select u.*, (select max(l.data) from logins l where l.id_utilizador=u.id) ultimo_acesso"
							+ " from utilizadores u where u.tenant_id=? and u.estado in ('0','1','2')");

			preparedStatement.setInt(1, parmTenantID);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				utilizadorData = new UtilizadorData(rs.getInt("id"), rs.getString("nome"), rs.getString("user"),
						rs.getString("perfil"), rs.getString("email"), rs.getString("estado"));
				utilizadorData.setIdJogador(getInteger(rs, "id_jogador"));
				utilizadorData.setIdStaff(getInteger(rs, "id_staff"));
				utilizadorData.setUltimoAcesso(rs.getTimestamp("ultimo_acesso"));
				utilizadores.add(utilizadorData);
			}

			return utilizadores;

		} catch (SQLException e) {
			log.error("Erro em getCodebyUser: " + e.getMessage(), e);
		}

		return null;
	}

	public ArrayList<UtilizadorParaAtivarData> getAllUserWait(int parmTenantID) {

		
		UtilizadorParaAtivarData utilizadorParaAtivarData = null;
		ArrayList<UtilizadorParaAtivarData> utilizadores = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select * from utilizadores_ativar where estado=0 and tenant_id=?");

			preparedStatement.setInt(1, parmTenantID);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				utilizadorParaAtivarData = new UtilizadorParaAtivarData(rs.getString("user"), rs.getString("estado"),
						rs.getString("ids_escalao"), rs.getString("Nome"), rs.getString("email"),
						rs.getString("perfil"), rs.getString("code"));
				utilizadores.add(utilizadorParaAtivarData);
			}

			return utilizadores;

		} catch (SQLException e) {
			log.error("Erro em getAllUser: " + e.getMessage(), e);
		}

		return null;
	}

	public ArrayList<EscalaoData> getEscaloesByUser(int parmUserId) {

		
		EscalaoData escalao = null;
		ArrayList<EscalaoData> escaloes = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select * from utilizadores_escalao inner join escalao_epoca on escalao_epoca.id=utilizadores_escalao.id_escalao_epoca where id_utilizador=?");

			preparedStatement.setInt(1, parmUserId);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				escalao = new EscalaoData(rs.getInt("id_escalao_epoca"), rs.getString("nome"));
				escaloes.add(escalao);
			}

			return escaloes;

		} catch (SQLException e) {
			log.error("Erro em getAllUserWait: " + e.getMessage(), e);
		}

		return null;
	}

	public UtilizadorData getUser(int parmIdUser, int parmTenantID) {

		
		UtilizadorData utilizadorData = null;

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select * from utilizadores where tenant_id=? and id=?");

			preparedStatement.setInt(1, parmTenantID);
			preparedStatement.setInt(2, parmIdUser);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				utilizadorData = new UtilizadorData(rs.getInt("id"), rs.getString("nome"), rs.getString("user"),
						rs.getString("perfil"), rs.getString("email"), rs.getString("estado"));
				utilizadorData.setIdJogador(getInteger(rs, "id_jogador"));
				utilizadorData.setIdStaff(getInteger(rs, "id_staff"));

			}

			return utilizadorData;

		} catch (SQLException e) {
			log.error("Erro em getEscaloesByUser: " + e.getMessage(), e);
		}

		return null;
	}

	public UtilizadorData getUserByUserName(String parmUserName, int parmTenantID) {

		
		UtilizadorData utilizadorData = null;

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select * from utilizadores where tenant_id=? and user=?");

			preparedStatement.setInt(1, parmTenantID);
			preparedStatement.setString(2, parmUserName);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				utilizadorData = new UtilizadorData(rs.getInt("id"), rs.getString("nome"), rs.getString("user"),
						rs.getString("perfil"), rs.getString("email"), rs.getString("estado"));

			}

			

			if (utilizadorData == null) {

				preparedStatement = conn
						.prepareStatement("select * from utilizadores_ativar where tenant_id=? and user=?");

				preparedStatement.setInt(1, parmTenantID);
				preparedStatement.setString(2, parmUserName);

				rs = preparedStatement.executeQuery();

				if (rs == null) {
					return null;
				}

				while (rs.next()) {

					utilizadorData = new UtilizadorData(0, rs.getString("nome"), rs.getString("user"),
							rs.getString("perfil"), rs.getString("email"), "0");

				}

			}


			return utilizadorData;

		} catch (SQLException e) {
			log.error("Erro em getUser: " + e.getMessage(), e);
		}

		return null;
	}

	public ArrayList<HistoricoLoginData> getHistoricoLogins() {

		
		HistoricoLoginData hosHistoricoLoginData = null;
		ArrayList<HistoricoLoginData> listaHistorico = new ArrayList<HistoricoLoginData>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn
					.prepareStatement("select l.id_utilizador, l.data, l.user, l.tenant_name, l.metodo, u.nome nome_utilizador"
							+ " from logins l left join utilizadores u on u.id = l.id_utilizador order by l.data desc LIMIT 500");

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return null;
			}

			while (rs.next()) {

				hosHistoricoLoginData = new HistoricoLoginData(rs.getString("user"), rs.getTimestamp("data"), rs.getString("tenant_name"));
				hosHistoricoLoginData.setMetodo(rs.getString("metodo"));
				hosHistoricoLoginData.setNomeUtilizador(rs.getString("nome_utilizador"));
				listaHistorico.add(hosHistoricoLoginData);
			}

			return listaHistorico;

		} catch (SQLException e) {
			log.error("Erro em getUserByUserName: " + e.getMessage(), e);
		}

		return null;
	}

	/** Perfil atual do utilizador (null se nao existir ou nao tiver perfil). */
	private String getPerfilUtilizador(Connection conn, int parmUserId) throws SQLException {
		PreparedStatement preparedStatement = conn.prepareStatement("select perfil from utilizadores where id=?");
		preparedStatement.setInt(1, parmUserId);
		ResultSet rs = preparedStatement.executeQuery();
		return rs.next() ? rs.getString("perfil") : null;
	}

	/** Ficha de staff ligada ao utilizador (null se nao estiver ligada). */
	private Integer getIdStaffUtilizador(Connection conn, int parmUserId) throws SQLException {
		PreparedStatement preparedStatement = conn.prepareStatement("select id_staff from utilizadores where id=?");
		preparedStatement.setInt(1, parmUserId);
		ResultSet rs = preparedStatement.executeQuery();
		return rs.next() ? getInteger(rs, "id_staff") : null;
	}

	/** @throws ConflitoException se a conta for ATLETA (nao tem escaloes) ou ligada a staff e nao ADMIN */
	public boolean updateUserWithEscaloes(ArrayList<Integer> parmEscaloes, int parmUserId) {



		try (Connection conn = dbUtils.getConnection()) {
			String perfilAtual = getPerfilUtilizador(conn, parmUserId);
			if (isPerfilAtleta(perfilAtual)) {
				throw new ConflitoException("Uma conta de atleta não tem escalões.");
			}
			if (getIdStaffUtilizador(conn, parmUserId) != null && !isPerfil(perfilAtual, Identidade.PERFIL_ADMIN)) {
				throw new ConflitoException("As equipas de uma conta de staff vêm do plantel.");
			}

			// PRIMEIRO APAGA OS ESCALOES DA EPOCA ATUAL
			PreparedStatement preparedStatement = conn
					.prepareStatement("delete from utilizadores_escalao  where  id_utilizador =?\r\n"
							+ "and exists (select *from escalao_epoca inner join epoca on id_epoca=epoca.id\r\n"
							+ "where estado='1' and escalao_epoca.id=id_escalao_epoca\r\n" + " )");

			preparedStatement.setInt(1, parmUserId);

			preparedStatement.executeUpdate();

			

			// insere os escaloes:

			for (int i = 0; i < parmEscaloes.size(); i++) {
				Integer valor = parmEscaloes.get(i);

				preparedStatement = conn
						.prepareStatement("INSERT INTO utilizadores_escalao VALUES (?,?) ");

				preparedStatement.setInt(1, parmUserId);
				preparedStatement.setInt(2, valor);

				preparedStatement.executeUpdate();

				

			}


			return true;

		} catch (SQLException e) {
			log.error("Erro no método: " + e.getMessage(), e);
			return false;
		}
	}

	/**
	 * @throws ConflitoException se o pedido mudar o perfil de ou para ATLETA, der a uma conta
	 *                           ligada a staff um perfil que nao seja ADMIN nem o atual (exceto
	 *                           voltar de ADMIN ao calculado), ou der STAFF a uma conta solta (D-D)
	 */
	public boolean updateUser(int parmUserId, UtilizadorData parmUserData) {



		try (Connection conn = dbUtils.getConnection()) {
			// o perfil ATLETA so se cria por convite e nao se troca (R5, R20)
			String perfilAtual = getPerfilUtilizador(conn, parmUserId);
			String perfilPedido = parmUserData.getPerfil();
			if (isPerfilAtleta(perfilAtual) != isPerfilAtleta(perfilPedido)) {
				throw new ConflitoException("Não é possível mudar o perfil de ou para ATLETA.");
			}
			Integer idStaff = getIdStaffUtilizador(conn, parmUserId);
			// de ADMIN para TREINADOR ou STAFF: grava e recalcula o perfil a partir do plantel (Q12)
			boolean recalcula = false;
			if (idStaff != null) {
				boolean mesmo = perfilPedido != null && perfilAtual != null
						&& perfilPedido.trim().equalsIgnoreCase(perfilAtual.trim());
				if (!mesmo && !isPerfil(perfilPedido, Identidade.PERFIL_ADMIN)) {
					if (isPerfil(perfilAtual, Identidade.PERFIL_ADMIN) && (isPerfil(perfilPedido, Identidade.PERFIL_TREINADOR)
							|| isPerfil(perfilPedido, Identidade.PERFIL_STAFF))) {
						recalcula = true;
					} else {
						throw new ConflitoException("O perfil de uma conta de staff vem da função na equipa.");
					}
				}
			} else if (isPerfil(perfilPedido, Identidade.PERFIL_STAFF) && !isPerfil(perfilAtual, Identidade.PERFIL_STAFF)) {
				throw new ConflitoException("O perfil STAFF só se atribui por convite de staff.");
			}

			PreparedStatement preparedStatement = conn
					.prepareStatement("update utilizadores SET nome=?, perfil=?, email=? where id=?");

			preparedStatement.setString(1, parmUserData.getNome());
			preparedStatement.setString(2, parmUserData.getPerfil());
			preparedStatement.setString(3, parmUserData.getEmail());
			preparedStatement.setInt(4, parmUserId);

			preparedStatement.executeUpdate();

			if (recalcula) {
				recalculaContaStaff(conn, idStaff);
			}

			return true;

		} catch (SQLException e) {
			log.error("Erro no método: " + e.getMessage(), e);
			return false;
		}
	}

	public boolean updatePWD(int parmUserId, String parmPWD) {

		

		try (Connection conn = dbUtils.getConnection()) {
			// PRIMEIRO APAGA OS ESCALOES DA EPOCA ATUAL
			PreparedStatement preparedStatement = conn
					.prepareStatement("update utilizadores SET password=? where id=?");

			preparedStatement.setString(1, PasswordUtils.encodeIfNeeded(parmPWD));
			preparedStatement.setInt(2, parmUserId);

			preparedStatement.executeUpdate();


			return true;

		} catch (SQLException e) {
			log.error("Erro no método: " + e.getMessage(), e);
			return false;
		}
	}

	public boolean enableUser(int parmUserId) {

		

		try (Connection conn = dbUtils.getConnection()) {
			// PRIMEIRO APAGA OS ESCALOES DA EPOCA ATUAL
			PreparedStatement preparedStatement = conn
					.prepareStatement("update utilizadores SET estado='1' where id=?");

			preparedStatement.setInt(1, parmUserId);

			preparedStatement.executeUpdate();


			return true;

		} catch (SQLException e) {
			log.error("Erro no método: " + e.getMessage(), e);
			return false;
		}
	}

	public boolean resetPWD(int parmUserId) {

		

		try (Connection conn = dbUtils.getConnection()) {
			// COLOCA UTILIZADOR NUM ESTADO DE AGUARDA PWD
			PreparedStatement preparedStatement = conn
					.prepareStatement("update utilizadores SET estado='2' where id=?");

			preparedStatement.setInt(1, parmUserId);

			preparedStatement.executeUpdate();

			// APAGA POSSIVEIS REGISTOS EM ATIVAÇÃO

			preparedStatement = conn.prepareStatement(
					"SELECT u.user, u.nome, u.email, u.perfil, u.tenant_id, u.id_jogador, u.id_staff, ue.id_escalao_epoca "
							+ "FROM utilizadores u LEFT JOIN utilizadores_escalao ue ON u.id = ue.id_utilizador WHERE u.id=?");

			preparedStatement.setInt(1, parmUserId);

			ResultSet rs = preparedStatement.executeQuery();

			if (rs == null) {
				return false;
			}

			String tmpIdsEscalao = "";
			String user = null;
			String nome = null;
			String email = null;
			String perfil = null;
			int tenantId = 0;
			Integer idJogador = null;
			Integer idStaff = null;

			while (rs.next()) {

				if (rs.getString("id_escalao_epoca") != null) {
					tmpIdsEscalao += rs.getString("id_escalao_epoca") + ";";
				}

				user = rs.getString("user");
				nome = rs.getString("nome");
				email = rs.getString("email");
				perfil = rs.getString("perfil");
				tenantId = rs.getInt("tenant_id");
				idJogador = getInteger(rs, "id_jogador");
				idStaff = getInteger(rs, "id_staff");

			}

			if (user == null) {
				return false;
			}

			//retira o ultimo ; do tmpIdsEscalao
			if (tmpIdsEscalao.endsWith(";")) {
				tmpIdsEscalao = tmpIdsEscalao.substring(0, tmpIdsEscalao.length() - 1);
			}
			

			// o pendente mantem o jogador e o staff da conta (CA15); sem verificacao de username, que ja existe
			inserirUtilizadorParaAtivar(user, tmpIdsEscalao, nome, email, perfil, tenantId, idJogador, idStaff);


			return true;

		} catch (SQLException e) {
			log.error("Erro no método: " + e.getMessage(), e);
			return false;
		}
	}

	public boolean disableUser(int parmUserId) {

		

		try (Connection conn = dbUtils.getConnection()) {
			// PRIMEIRO APAGA OS ESCALOES DA EPOCA ATUAL
			PreparedStatement preparedStatement = conn
					.prepareStatement("update utilizadores SET estado='0' where id=?");

			preparedStatement.setInt(1, parmUserId);

			preparedStatement.executeUpdate();


			return true;

		} catch (SQLException e) {
			log.error("Erro no método: " + e.getMessage(), e);
			return false;
		}
	}

	private String getLinkAtivacao(String parmCode, int parmTenantID) {
		return "https://sm.com.pt/" + tenantProperties.getTenant_id().get(String.valueOf(parmTenantID)).get("name")
				+ "/#/ativeuser?code=" + parmCode;
	}

	/** Email de convite de atleta (Q10), usado no convite e no reenvio. */
	private boolean enviarEmailConviteAtleta(String parmEmail, String parmNomeJogador, String parmCode,
			int parmTenantID) {
		String clube = tenantProperties.getTenant_id().get(String.valueOf(parmTenantID)).get("name");
		String nomeJogador = parmNomeJogador == null ? "" : parmNomeJogador;
		String texto = "O clube <b>" + HtmlUtils.htmlEscape(clube) + "</b> convidou-o a aceder à ficha de atleta de <b>"
				+ HtmlUtils.htmlEscape(nomeJogador)
				+ "</b> na plataforma Sports Manager. Para ativar o acesso, clique no botão abaixo.";

		return enviarEmailConvite(parmEmail, "Convite de acesso à ficha de atleta - Sports Manager | " + clube, clube,
				"O clube " + clube + " convidou-o a aceder à ficha de atleta de " + nomeJogador + ".", "Olá,", texto,
				"Aceitar convite", getLinkAtivacao(parmCode, parmTenantID),
				"Se não esperava este convite, pode ignorar este email.");
	}

	/** Email de convite de staff (R8), usado no convite e no reenvio. */
	private boolean enviarEmailConviteStaff(String parmEmail, String parmNomeStaff, String parmCode,
			int parmTenantID) {
		String clube = tenantProperties.getTenant_id().get(String.valueOf(parmTenantID)).get("name");
		String texto = "O clube <b>" + HtmlUtils.htmlEscape(clube)
				+ "</b> convidou-o, como elemento do staff, a aceder à plataforma Sports Manager."
				+ " Para ativar o acesso, clique no botão abaixo.";

		return enviarEmailConvite(parmEmail, "Convite de acesso de staff - Sports Manager | " + clube, clube,
				"O clube " + clube + " convidou-o a aceder ao Sports Manager como elemento do staff.",
				"Olá " + (parmNomeStaff == null ? "" : parmNomeStaff) + ",", texto, "Aceitar convite",
				getLinkAtivacao(parmCode, parmTenantID), "Se não esperava este convite, pode ignorar este email.");
	}

	/**
	 * Envia um email de convite/ativacao com o template comum, com o logotipo SM e,
	 * se existir em resources/email, o do clube (inline por CID). Sem o logotipo do
	 * clube, o cabecalho fica so com o nome.
	 */
	private boolean enviarEmailConvite(String parmEmail, String parmAssunto, String parmClube, String parmPreheader,
			String parmTitulo, String parmTextoHtml, String parmBotao, String parmLink, String parmNota) {
		Map<String, String> imagens = new LinkedHashMap<>();
		imagens.put(EmailConviteTemplate.CID_SM, EmailConviteTemplate.LOGO_SM);
		String logoClube = EmailConviteTemplate.logoClube(parmClube);
		boolean comLogoClube = logoClube != null && new ClassPathResource(logoClube).exists();
		if (comLogoClube) {
			imagens.put(EmailConviteTemplate.CID_CLUBE, logoClube);
		}
		String html = EmailConviteTemplate.convite(parmClube, comLogoClube, parmPreheader, parmTitulo, parmTextoHtml,
				parmBotao, parmLink, parmNota);
		return emailService.enviarEmailHtml(parmEmail, parmAssunto, html, imagens);
	}

	public String reenviarEmailAtivacao(UtilizadorParaAtivarData parmUtilizadorData, int parmTenantID) {
		String enderecoEmail = parmUtilizadorData.getEmail();

		return enviarEmailAtivacao(parmUtilizadorData.getUser(), enderecoEmail, parmUtilizadorData.getNome(),
				parmTenantID) ? "Email de ativação enviado com sucesso para " + enderecoEmail
						: "Erro ao enviar email de ativação para " + enderecoEmail;
	}

	/**
	 * Reenvio do convite pela Administracao (so ADMIN). Se o envio tiver sucesso, o
	 * email passa a ficar gravado no pendente (Q3).
	 *
	 * @throws PedidoInvalidoException user ou email vazios, email invalido ou com mais de 100 caracteres
	 * @throws ConflitoException sem pendente, ou falha no envio (nada e gravado)
	 */
	public String reenviarConvite(UtilizadorParaAtivarData parmDados, int parmTenantID) {

		String user = parmDados.getUser();
		String email = parmDados.getEmail() == null ? "" : parmDados.getEmail().trim();
		if (user == null || user.trim().isEmpty() || email.isEmpty()) {
			throw new PedidoInvalidoException("O utilizador e o email são obrigatórios.");
		}
		// utilizadores_ativar.email e varchar(100)
		if (email.length() > 100 || !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
			throw new PedidoInvalidoException("O email não é válido.");
		}
		if (getCodebyUser(user, parmTenantID) == null) {
			throw new ConflitoException("O convite já não está pendente.");
		}
		if (!enviarEmailAtivacao(user, email, parmDados.getNome(), parmTenantID)) {
			throw new ConflitoException("Não foi possível enviar o email para " + email + ".");
		}

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"update utilizadores_ativar set email=? where user=? and tenant_id=? and estado='0'");
			preparedStatement.setString(1, email);
			preparedStatement.setString(2, user);
			preparedStatement.setInt(3, parmTenantID);
			preparedStatement.executeUpdate();
		} catch (SQLException e) {
			log.error("Erro em reenviarConvite: " + e.getMessage(), e);
		}

		return "Email de ativação enviado para " + email + ".";
	}

	/** Envia o email de ativacao do pendente do user no tenant. Falso se nao houver pendente ou o envio falhar. */
	private boolean enviarEmailAtivacao(String parmUser, String parmEmail, String parmNome, int parmTenantID) {
		String enderecoEmail = parmEmail;

		// pendente do user no tenant (E2): codigo e, se for ATLETA, o nome do jogador
		String codigoAtivacao = null;
		String perfil = null;
		String nomeJogador = null;
		Integer idStaff = null;
		String nomeStaff = null;
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select ua.code, ua.perfil, j.nome nome_jogador, ua.id_staff, ua.nome from utilizadores_ativar ua\r\n"
							+ "left join jogador j on j.id=ua.id_jogador\r\n"
							+ "where ua.estado='0' and ua.user=? and ua.tenant_id=?");
			preparedStatement.setString(1, parmUser);
			preparedStatement.setInt(2, parmTenantID);
			ResultSet rs = preparedStatement.executeQuery();
			while (rs.next()) {
				codigoAtivacao = rs.getString("code");
				perfil = rs.getString("perfil");
				nomeJogador = rs.getString("nome_jogador");
				idStaff = getInteger(rs, "id_staff");
				nomeStaff = rs.getString("nome");
			}
		} catch (SQLException e) {
			log.error("Erro em reenviarEmailAtivacao: " + e.getMessage(), e);
		}

		if (codigoAtivacao == null) {
			return false;
		}

		if (isPerfilAtleta(perfil)) {
			return enviarEmailConviteAtleta(enderecoEmail, nomeJogador, codigoAtivacao, parmTenantID);
		}
		if (idStaff != null) {
			return enviarEmailConviteStaff(enderecoEmail, nomeStaff, codigoAtivacao, parmTenantID);
		}

		String clube = tenantProperties.getTenant_id().get(String.valueOf(parmTenantID)).get("name");
		String texto = "Obrigado por se registar na plataforma <b>Sports Manager - " + HtmlUtils.htmlEscape(clube)
				+ "</b>. Para concluir o seu registo, clique no botão abaixo.";

		return enviarEmailConvite(enderecoEmail, "Ative a sua conta - Sports Manager | " + clube, clube,
				"Falta só um passo para concluir o seu registo no Sports Manager.",
				"Olá " + (parmNome == null ? "" : parmNome) + ",", texto, "Ativar conta",
				getLinkAtivacao(codigoAtivacao, parmTenantID), "Se não se registou, pode ignorar este email.");
	}

}
