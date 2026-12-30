package sm.core.helper;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.yubico.webauthn.AssertionRequest;
import com.yubico.webauthn.AssertionResult;
import com.yubico.webauthn.CredentialRepository;
import com.yubico.webauthn.FinishAssertionOptions;
import com.yubico.webauthn.FinishRegistrationOptions;
import com.yubico.webauthn.RegisteredCredential;
import com.yubico.webauthn.RegistrationResult;
import com.yubico.webauthn.RelyingParty;
import com.yubico.webauthn.StartAssertionOptions;
import com.yubico.webauthn.StartRegistrationOptions;
import com.yubico.webauthn.data.AttestationConveyancePreference;
import com.yubico.webauthn.data.AuthenticatorAssertionResponse;
import com.yubico.webauthn.data.AuthenticatorAttachment;
import com.yubico.webauthn.data.AuthenticatorSelectionCriteria;
import com.yubico.webauthn.data.ByteArray;
import com.yubico.webauthn.data.ClientAssertionExtensionOutputs;
import com.yubico.webauthn.data.PublicKeyCredential;
import com.yubico.webauthn.data.PublicKeyCredentialCreationOptions;
import com.yubico.webauthn.data.PublicKeyCredentialDescriptor;
import com.yubico.webauthn.data.RelyingPartyIdentity;
import com.yubico.webauthn.data.ResidentKeyRequirement;
import com.yubico.webauthn.data.UserIdentity;
import com.yubico.webauthn.data.UserVerificationRequirement;

import sm.core.config.PasskeyProperties;
import sm.core.data.PasskeyData;
import sm.core.data.PasskeyVerificacaoData;
import sm.core.security.AcessoNegadoException;
import sm.core.security.ConflitoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;
import sm.core.utils.TenantProperties;

/**
 * Entrada com impressao digital (passkeys/WebAuthn, desenho login-impressao-digital B7). Desafios pendentes em
 * memoria (D3), credenciais em {@code utilizadores_passkey} (V27). Nunca regista em log o corpo, o desafio, o
 * idDesafio, a assinatura, a chave publica nem o credential id: so ids internos.
 */
@Component
public class PasskeyHelper {

	private static final Logger log = LoggerFactory.getLogger(PasskeyHelper.class);

	public static final String MSG_INDISPONIVEL = "Entrada com impressão digital indisponível.";
	/** Motivo da recusa da biblioteca (ex.: origem incorreta), numa linha e curto. Nao contem chaves nem desafios. */
	static String motivo(Throwable e) {
		String m = e.getMessage() == null ? "" : e.getMessage().replaceAll("\\s+", " ").trim();
		return m.length() > 200 ? m.substring(0, 200) + "..." : m;
	}

	public static final String MSG_ATIVAR_EXPIROU = "O pedido expirou. Carregue de novo em Ativar e confirme com a impressão digital logo a seguir.";
	public static final String MSG_ATIVAR_FALHOU = "Não foi possível ativar. Pode continuar a entrar com a palavra-passe.";
	public static final String MSG_LIMITE = "Já tem 10 aparelhos ativados. Remova um em 'Os meus aparelhos'.";
	public static final String MSG_JA_ATIVADO = "Este aparelho já está ativado.";
	public static final String MSG_NAO_ENCONTRADO = "Aparelho não encontrado.";

	static final int MAX_POR_CONTA = 10;
	static final int TETO = 2000;
	static final long VALIDADE_MS = 120_000L;
	private static final String REGISTO = "REGISTO";
	private static final String ENTRADA = "ENTRADA";

	private static final SecureRandom SECURE_RANDOM = new SecureRandom();

	/** Desafio pendente: tipo, tenant, conta (so no registo), pedido Yubico em JSON e expiracao. */
	private record Pendente(String tipo, int tenant, Integer idUtilizador, String pedidoJson, long expira) {
	}

	/** Entrada verificada: a conta e a passkey usada. */
	public record Entrada(int idUtilizador, int idPasskey) {
	}

	// shortcut: em memoria, so uma instancia do backend; com replicas, passar para BD ou cache partilhada
	private final Map<String, Pendente> pendentes = new ConcurrentHashMap<>();

	private final DBUtils dbUtils;
	private final TenantProperties tenantProperties;
	private final PasskeyProperties passkeyProperties;
	private final FuncionalidadeHelper funcionalidadeHelper;

	public PasskeyHelper(DBUtils dbUtils, TenantProperties tenantProperties, PasskeyProperties passkeyProperties,
			FuncionalidadeHelper funcionalidadeHelper) {
		this.dbUtils = dbUtils;
		this.tenantProperties = tenantProperties;
		this.passkeyProperties = passkeyProperties;
		this.funcionalidadeHelper = funcionalidadeHelper;
	}

	// ---------------------------------------------------------------- desafios

	private String guarda(String parmTipo, int parmTenant, Integer parmIdUtilizador, String parmPedidoJson) {
		long agora = System.currentTimeMillis();
		if (parmIdUtilizador != null) {
			// no maximo 1 registo pendente por conta: o novo substitui o anterior
			pendentes.values().removeIf(p -> REGISTO.equals(p.tipo()) && parmIdUtilizador.equals(p.idUtilizador()));
		}
		if (pendentes.size() >= TETO) {
			pendentes.values().removeIf(p -> p.expira() < agora);
			if (pendentes.size() >= TETO) {
				log.warn("PasskeyHelper | guarda | teto de desafios pendentes atingido");
				throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS);
			}
		}
		byte[] bytes = new byte[32];
		SECURE_RANDOM.nextBytes(bytes);
		String idDesafio = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
		pendentes.put(idDesafio, new Pendente(parmTipo, parmTenant, parmIdUtilizador, parmPedidoJson,
				agora + VALIDADE_MS));
		return idDesafio;
	}

	/** Uso unico: remove sempre; {@code null} se nao existir ou tiver expirado. */
	private Pendente consome(String parmIdDesafio) {
		if (parmIdDesafio == null || parmIdDesafio.isBlank()) {
			return null;
		}
		Pendente pendente = pendentes.remove(parmIdDesafio);
		if (pendente == null || pendente.expira() < System.currentTimeMillis()) {
			return null;
		}
		return pendente;
	}

	// ---------------------------------------------------------------- configuracao

	private String nomeTenant(int parmTenant) {
		Map<String, Map<String, String>> tenants = tenantProperties.getTenant_id();
		Map<String, String> tenant = tenants == null ? null : tenants.get(String.valueOf(parmTenant));
		String nome = tenant == null ? null : tenant.get("name");
		return nome == null || nome.isBlank() ? null : nome;
	}

	/**
	 * Configuracao global preenchida, tenant conhecido e LOGIN_PASSKEY ligada no tenant. A leitura da BD fica em
	 * ultimo (sem configuracao nao vai a BD); erro de BD = indisponivel.
	 */
	public boolean disponivel(int parmTenant) {
		return passkeyProperties.configurado() && nomeTenant(parmTenant) != null
				&& funcionalidadeHelper.isAtiva(parmTenant, FuncionalidadeHelper.LOGIN_PASSKEY);
	}

	private void exigeDisponivel(int parmTenant) {
		if (!disponivel(parmTenant)) {
			throw new PedidoInvalidoException(MSG_INDISPONIVEL);
		}
	}

	/** Construido a pedido (barato): segue a configuracao atual. {@code parmIdConta} so no registo. */
	private RelyingParty relyingParty(Integer parmIdConta) {
		Set<String> origens = new HashSet<>();
		for (String origem : passkeyProperties.getOrigens()) {
			if (origem != null && !origem.isBlank()) {
				origens.add(origem.trim());
			}
		}
		return RelyingParty.builder()
				.identity(RelyingPartyIdentity.builder().id(passkeyProperties.getRpId().trim())
						.name(passkeyProperties.getRpNome()).build())
				.credentialRepository(new Repositorio(parmIdConta)).origins(origens).allowOriginPort(false)
				.allowOriginSubdomain(false).validateSignatureCounter(false)
				.attestationConveyancePreference(AttestationConveyancePreference.NONE).build();
	}

	/** userHandle (D4): bytes UTF-8 do utilizadores.id em decimal. */
	private static ByteArray userHandle(int parmIdUtilizador) {
		return new ByteArray(String.valueOf(parmIdUtilizador).getBytes(StandardCharsets.UTF_8));
	}

	private static Integer idDoUserHandle(ByteArray parmUserHandle) {
		if (parmUserHandle == null) {
			return null;
		}
		try {
			return Integer.valueOf(new String(parmUserHandle.getBytes(), StandardCharsets.UTF_8));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * CredentialRepository da Yubico sobre {@code utilizadores_passkey}. O username Yubico e o id da conta em texto;
	 * no registo, as credenciais a excluir sao as da conta {@code idConta} (o name do UserIdentity e "user · clube").
	 * Erros de BD: vazio (recusa).
	 */
	private class Repositorio implements CredentialRepository {

		private final Integer idConta;

		Repositorio(Integer parmIdConta) {
			this.idConta = parmIdConta;
		}

		@Override
		public Set<PublicKeyCredentialDescriptor> getCredentialIdsForUsername(String parmUsername) {
			Set<PublicKeyCredentialDescriptor> ids = new HashSet<>();
			if (idConta == null) {
				return ids;
			}
			try (Connection conn = dbUtils.getConnection()) {
				PreparedStatement ps = conn
						.prepareStatement("select id_credencial from utilizadores_passkey where id_utilizador=?");
				ps.setInt(1, idConta);
				ResultSet rs = ps.executeQuery();
				while (rs.next()) {
					ids.add(PublicKeyCredentialDescriptor.builder().id(new ByteArray(rs.getBytes("id_credencial")))
							.build());
				}
			} catch (SQLException e) {
				log.error("Erro em PasskeyHelper.getCredentialIdsForUsername: " + e.getMessage(), e);
			}
			return ids;
		}

		@Override
		public Optional<ByteArray> getUserHandleForUsername(String parmUsername) {
			try {
				return Optional.of(userHandle(Integer.parseInt(parmUsername)));
			} catch (NumberFormatException e) {
				return Optional.empty();
			}
		}

		@Override
		public Optional<String> getUsernameForUserHandle(ByteArray parmUserHandle) {
			Integer id = idDoUserHandle(parmUserHandle);
			return id == null ? Optional.empty() : Optional.of(String.valueOf(id));
		}

		@Override
		public Optional<RegisteredCredential> lookup(ByteArray parmCredentialId, ByteArray parmUserHandle) {
			Integer id = idDoUserHandle(parmUserHandle);
			if (id == null) {
				return Optional.empty();
			}
			try (Connection conn = dbUtils.getConnection()) {
				PreparedStatement ps = conn.prepareStatement(
						"select chave_publica, contador from utilizadores_passkey where id_credencial=? and id_utilizador=?");
				ps.setBytes(1, parmCredentialId.getBytes());
				ps.setInt(2, id);
				ResultSet rs = ps.executeQuery();
				if (rs.next()) {
					return Optional.of(RegisteredCredential.builder().credentialId(parmCredentialId)
							.userHandle(parmUserHandle).publicKeyCose(new ByteArray(rs.getBytes("chave_publica")))
							.signatureCount(rs.getLong("contador")).build());
				}
			} catch (SQLException e) {
				log.error("Erro em PasskeyHelper.lookup: " + e.getMessage(), e);
			}
			return Optional.empty();
		}

		@Override
		public Set<RegisteredCredential> lookupAll(ByteArray parmCredentialId) {
			Set<RegisteredCredential> lista = new HashSet<>();
			try (Connection conn = dbUtils.getConnection()) {
				PreparedStatement ps = conn.prepareStatement(
						"select id_utilizador, chave_publica, contador from utilizadores_passkey where id_credencial=?");
				ps.setBytes(1, parmCredentialId.getBytes());
				ResultSet rs = ps.executeQuery();
				while (rs.next()) {
					lista.add(RegisteredCredential.builder().credentialId(parmCredentialId)
							.userHandle(userHandle(rs.getInt("id_utilizador")))
							.publicKeyCose(new ByteArray(rs.getBytes("chave_publica")))
							.signatureCount(rs.getLong("contador")).build());
				}
			} catch (SQLException e) {
				log.error("Erro em PasskeyHelper.lookupAll: " + e.getMessage(), e);
			}
			return lista;
		}
	}

	private static Map<String, Object> respostaDesafio(String parmIdDesafio, String parmOpcoesJson) throws Exception {
		Map<String, Object> resposta = new LinkedHashMap<>();
		resposta.put("idDesafio", parmIdDesafio);
		resposta.put("opcoes", new ObjectMapper().readTree(parmOpcoesJson));
		return resposta;
	}

	// ---------------------------------------------------------------- registo

	private static int contaPasskeys(Connection conn, int parmIdUtilizador) throws SQLException {
		PreparedStatement ps = conn.prepareStatement("select count(*) from utilizadores_passkey where id_utilizador=?");
		ps.setInt(1, parmIdUtilizador);
		ResultSet rs = ps.executeQuery();
		return rs.next() ? rs.getInt(1) : 0;
	}

	/** P4: opcoes de criacao para a conta do token. */
	public Map<String, Object> iniciaRegisto(Identidade parmIdentidade) {
		int tenant = parmIdentidade.getTenantId();
		exigeDisponivel(tenant);
		String user;
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement ps = conn
					.prepareStatement("select user from utilizadores where id=? and tenant_id=? and estado='1'");
			ps.setInt(1, parmIdentidade.getIdUtilizador());
			ps.setInt(2, tenant);
			ResultSet rs = ps.executeQuery();
			if (!rs.next()) {
				throw new AcessoNegadoException();
			}
			user = rs.getString("user");
			if (contaPasskeys(conn, parmIdentidade.getIdUtilizador()) >= MAX_POR_CONTA) {
				throw new ConflitoException(MSG_LIMITE);
			}
		} catch (SQLException e) {
			log.error("Erro em PasskeyHelper.iniciaRegisto: " + e.getMessage(), e);
			throw new IllegalStateException("Erro de BD em iniciaRegisto");
		}

		String nome = user + " · " + nomeTenant(tenant);
		try {
			PublicKeyCredentialCreationOptions opcoes = relyingParty(parmIdentidade.getIdUtilizador())
					.startRegistration(StartRegistrationOptions.builder()
							.user(UserIdentity.builder().name(nome).displayName(nome)
									.id(userHandle(parmIdentidade.getIdUtilizador())).build())
							.authenticatorSelection(AuthenticatorSelectionCriteria.builder()
									.authenticatorAttachment(AuthenticatorAttachment.PLATFORM)
									.residentKey(ResidentKeyRequirement.REQUIRED)
									.userVerification(UserVerificationRequirement.REQUIRED).build())
							.timeout(VALIDADE_MS).build());
			String idDesafio = guarda(REGISTO, tenant, parmIdentidade.getIdUtilizador(), opcoes.toJson());
			return respostaDesafio(idDesafio, opcoes.toCredentialsCreateJson());
		} catch (ResponseStatusException e) {
			throw e;
		} catch (Exception e) {
			log.error("PasskeyHelper | iniciaRegisto | tenant={} conta={} erro ao gerar opcoes: {}", tenant,
					parmIdentidade.getIdUtilizador(), e.getClass().getSimpleName());
			throw new IllegalStateException("Erro ao gerar opcoes de registo");
		}
	}

	/** P5: verifica a credencial criada e grava-a na conta do token. */
	public PasskeyData concluiRegisto(Identidade parmIdentidade, PasskeyVerificacaoData parmPedido,
			String parmUserAgent) {
		int tenant = parmIdentidade.getTenantId();
		int idUtilizador = parmIdentidade.getIdUtilizador();
		exigeDisponivel(tenant);
		Pendente pendente = parmPedido == null ? null : consome(parmPedido.getIdDesafio());
		if (pendente == null || !REGISTO.equals(pendente.tipo()) || pendente.tenant() != tenant
				|| pendente.idUtilizador() == null || pendente.idUtilizador() != idUtilizador
				|| parmPedido.getCredencial() == null) {
			log.info("PasskeyHelper | concluiRegisto | tenant={} conta={} recusado: desafio", tenant, idUtilizador);
			throw new PedidoInvalidoException(MSG_ATIVAR_EXPIROU);
		}

		RegistrationResult resultado;
		try {
			resultado = relyingParty(idUtilizador).finishRegistration(FinishRegistrationOptions.builder()
					.request(PublicKeyCredentialCreationOptions.fromJson(pendente.pedidoJson()))
					.response(PublicKeyCredential.parseRegistrationResponseJson(parmPedido.getCredencial().toString()))
					.build());
		} catch (Exception e) {
			log.info("PasskeyHelper | concluiRegisto | tenant={} conta={} recusado: verificacao ({}: {})", tenant,
					idUtilizador, e.getClass().getSimpleName(), motivo(e));
			throw new PedidoInvalidoException(MSG_ATIVAR_FALHOU);
		}

		String nomeAparelho = nomeAparelho(parmUserAgent);
		try (Connection conn = dbUtils.getConnection()) {
			conn.setAutoCommit(false);
			try {
				PreparedStatement ps = conn.prepareStatement(
						"select id from utilizadores where id=? and tenant_id=? and estado='1' for update");
				ps.setInt(1, idUtilizador);
				ps.setInt(2, tenant);
				if (!ps.executeQuery().next()) {
					conn.rollback();
					throw new AcessoNegadoException();
				}
				if (contaPasskeys(conn, idUtilizador) >= MAX_POR_CONTA) {
					conn.rollback();
					throw new ConflitoException(MSG_LIMITE);
				}
				ps = conn.prepareStatement(
						"insert into utilizadores_passkey (id_utilizador, id_credencial, chave_publica, contador, nome_aparelho, data_criacao) values (?, ?, ?, ?, ?, now())",
						PreparedStatement.RETURN_GENERATED_KEYS);
				ps.setInt(1, idUtilizador);
				ps.setBytes(2, resultado.getKeyId().getId().getBytes());
				ps.setBytes(3, resultado.getPublicKeyCose().getBytes());
				ps.setLong(4, resultado.getSignatureCount());
				ps.setString(5, nomeAparelho);
				ps.executeUpdate();
				ResultSet rs = ps.getGeneratedKeys();
				int idPasskey = rs.next() ? rs.getInt(1) : 0;
				conn.commit();

				for (PasskeyData passkey : lista(idUtilizador)) {
					if (passkey.getId() == idPasskey) {
						return passkey;
					}
				}
				PasskeyData passkey = new PasskeyData();
				passkey.setId(idPasskey);
				passkey.setNomeAparelho(nomeAparelho);
				return passkey;
			} catch (SQLIntegrityConstraintViolationException e) {
				conn.rollback();
				throw new ConflitoException(MSG_JA_ATIVADO);
			} catch (SQLException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}
		} catch (SQLException e) {
			log.error("Erro em PasskeyHelper.concluiRegisto: " + e.getMessage(), e);
			throw new IllegalStateException("Erro de BD em concluiRegisto");
		}
	}

	// ---------------------------------------------------------------- entrada

	/** P2: opcoes de entrada, sempre com a mesma forma e sem consultar passkeys (R20). */
	public Map<String, Object> iniciaEntrada(int parmTenant) {
		exigeDisponivel(parmTenant);
		try {
			AssertionRequest pedido = relyingParty(null).startAssertion(StartAssertionOptions.builder()
					.userVerification(UserVerificationRequirement.REQUIRED).timeout(VALIDADE_MS).build());
			String idDesafio = guarda(ENTRADA, parmTenant, null, pedido.toJson());
			return respostaDesafio(idDesafio, pedido.toCredentialsGetJson());
		} catch (ResponseStatusException e) {
			throw e;
		} catch (Exception e) {
			log.error("PasskeyHelper | iniciaEntrada | tenant={} erro ao gerar opcoes: {}", parmTenant,
					e.getClass().getSimpleName());
			throw new IllegalStateException("Erro ao gerar opcoes de entrada");
		}
	}

	/**
	 * P3: verifica a assinatura. {@code null} em qualquer recusa (resposta generica, R20); so os erros de BD da
	 * pre-verificacao e da atualizacao do contador sobem (500).
	 */
	public Entrada verificaEntrada(int parmTenant, PasskeyVerificacaoData parmPedido) {
		if (!disponivel(parmTenant)) {
			return null;
		}
		Pendente pendente = parmPedido == null ? null : consome(parmPedido.getIdDesafio());
		if (pendente == null || !ENTRADA.equals(pendente.tipo()) || pendente.tenant() != parmTenant
				|| parmPedido.getCredencial() == null) {
			log.info("PasskeyHelper | verificaEntrada | tenant={} recusada: desafio", parmTenant);
			return null;
		}

		PublicKeyCredential<AuthenticatorAssertionResponse, ClientAssertionExtensionOutputs> resposta;
		AssertionRequest pedido;
		try {
			resposta = PublicKeyCredential.parseAssertionResponseJson(parmPedido.getCredencial().toString());
			pedido = AssertionRequest.fromJson(pendente.pedidoJson());
		} catch (Exception e) {
			log.info("PasskeyHelper | verificaEntrada | tenant={} recusada: formato", parmTenant);
			return null;
		}

		// a credencial tem de ser de uma conta do tenant pedido (R9, CA6)
		int idPasskey;
		int idUtilizador;
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement ps = conn.prepareStatement(
					"select p.id, p.id_utilizador from utilizadores_passkey p inner join utilizadores u on u.id=p.id_utilizador "
							+ "where p.id_credencial=? and u.tenant_id=?");
			ps.setBytes(1, resposta.getId().getBytes());
			ps.setInt(2, parmTenant);
			ResultSet rs = ps.executeQuery();
			if (!rs.next()) {
				log.info("PasskeyHelper | verificaEntrada | tenant={} recusada: credencial desconhecida", parmTenant);
				return null;
			}
			idPasskey = rs.getInt("id");
			idUtilizador = rs.getInt("id_utilizador");
		} catch (SQLException e) {
			log.error("Erro em PasskeyHelper.verificaEntrada: " + e.getMessage(), e);
			throw new IllegalStateException("Erro de BD em verificaEntrada");
		}

		AssertionResult resultado;
		try {
			resultado = relyingParty(null)
					.finishAssertion(FinishAssertionOptions.builder().request(pedido).response(resposta).build());
		} catch (Exception e) {
			log.info("PasskeyHelper | verificaEntrada | tenant={} conta={} recusada: verificacao ({}: {})", parmTenant,
					idUtilizador, e.getClass().getSimpleName(), motivo(e));
			return null;
		}
		if (!resultado.isSuccess() || !Integer.valueOf(idUtilizador).equals(idDoUserHandle(resultado.getUserHandle()))) {
			log.info("PasskeyHelper | verificaEntrada | tenant={} conta={} recusada: assinatura", parmTenant,
					idUtilizador);
			return null;
		}
		if (!resultado.isSignatureCounterValid()) {
			log.info("PasskeyHelper | verificaEntrada | AUDITORIA | tenant={} conta={} passkey={} acao=CONTADOR_REGREDIU",
					parmTenant, idUtilizador, idPasskey);
			return null;
		}

		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement ps = conn.prepareStatement("update utilizadores_passkey set contador=? where id=?");
			ps.setLong(1, resultado.getSignatureCount());
			ps.setInt(2, idPasskey);
			ps.executeUpdate();
		} catch (SQLException e) {
			log.error("Erro em PasskeyHelper.verificaEntrada (contador): " + e.getMessage(), e);
			throw new IllegalStateException("Erro de BD em verificaEntrada");
		}
		return new Entrada(idUtilizador, idPasskey);
	}

	/** Ultimo uso, so depois do login concluido. Falha so em log (nao impede a entrada). */
	public void marcaUso(int parmIdPasskey) {
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement ps = conn
					.prepareStatement("update utilizadores_passkey set data_ultimo_uso=now() where id=?");
			ps.setInt(1, parmIdPasskey);
			ps.executeUpdate();
		} catch (SQLException e) {
			log.error("Erro em PasskeyHelper.marcaUso: " + e.getMessage(), e);
		}
	}

	// ---------------------------------------------------------------- listas e remocoes

	private static final String SQL_LISTA = "select p.id, p.nome_aparelho, p.data_criacao, p.data_ultimo_uso "
			+ "from utilizadores_passkey p inner join utilizadores u on u.id=p.id_utilizador ";

	private ArrayList<PasskeyData> listaSql(String parmSql, int... parmValores) {
		ArrayList<PasskeyData> lista = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement ps = conn.prepareStatement(parmSql);
			for (int i = 0; i < parmValores.length; i++) {
				ps.setInt(i + 1, parmValores[i]);
			}
			ResultSet rs = ps.executeQuery();
			while (rs.next()) {
				PasskeyData passkey = new PasskeyData();
				passkey.setId(rs.getInt("id"));
				passkey.setNomeAparelho(rs.getString("nome_aparelho"));
				passkey.setDataCriacao(rs.getTimestamp("data_criacao"));
				passkey.setDataUltimoUso(rs.getTimestamp("data_ultimo_uso"));
				lista.add(passkey);
			}
		} catch (SQLException e) {
			log.error("Erro em PasskeyHelper.lista: " + e.getMessage(), e);
			throw new IllegalStateException("Erro de BD em lista");
		}
		return lista;
	}

	/** Passkeys da conta (id ja validado pelo token), mais recentes primeiro. */
	public List<PasskeyData> lista(int parmIdUtilizador) {
		return listaSql(SQL_LISTA + "where p.id_utilizador=? order by p.data_criacao desc, p.id desc",
				parmIdUtilizador);
	}

	/** Passkeys da conta, so se a conta for do tenant. */
	public List<PasskeyData> listaDoTenant(int parmIdUtilizador, int parmTenant) {
		return listaSql(SQL_LISTA + "where p.id_utilizador=? and u.tenant_id=? order by p.data_criacao desc, p.id desc",
				parmIdUtilizador, parmTenant);
	}

	private int executa(String parmSql, int... parmValores) {
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement ps = conn.prepareStatement(parmSql);
			for (int i = 0; i < parmValores.length; i++) {
				ps.setInt(i + 1, parmValores[i]);
			}
			return ps.executeUpdate();
		} catch (SQLException e) {
			log.error("Erro em PasskeyHelper.remove: " + e.getMessage(), e);
			throw new IllegalStateException("Erro de BD em remove");
		}
	}

	/** Remove uma passkey da propria conta; 400 se nao existir ou for de outra conta. */
	public void removeDaConta(int parmIdUtilizador, int parmIdPasskey) {
		if (executa("delete from utilizadores_passkey where id=? and id_utilizador=?", parmIdPasskey,
				parmIdUtilizador) == 0) {
			throw new PedidoInvalidoException(MSG_NAO_ENCONTRADO);
		}
	}

	/** ADMIN: remove uma passkey de uma conta do tenant; 400 se nao existir. */
	public void removeDoTenant(int parmIdUtilizador, int parmIdPasskey, int parmTenant) {
		if (executa("delete p from utilizadores_passkey p inner join utilizadores u on u.id=p.id_utilizador "
				+ "where p.id=? and p.id_utilizador=? and u.tenant_id=?", parmIdPasskey, parmIdUtilizador,
				parmTenant) == 0) {
			throw new PedidoInvalidoException(MSG_NAO_ENCONTRADO);
		}
	}

	/** ADMIN: remove todas as passkeys de uma conta do tenant (idempotente). Devolve quantas. */
	public int removeTodasDoTenant(int parmIdUtilizador, int parmTenant) {
		return executa("delete p from utilizadores_passkey p inner join utilizadores u on u.id=p.id_utilizador "
				+ "where p.id_utilizador=? and u.tenant_id=?", parmIdUtilizador, parmTenant);
	}

	/** Redefinicao da palavra-passe (R18): remove todas, na ligacao de quem chama. */
	public int removeTodasDaConta(Connection conn, int parmIdUtilizador) throws SQLException {
		PreparedStatement ps = conn.prepareStatement("delete from utilizadores_passkey where id_utilizador=?");
		ps.setInt(1, parmIdUtilizador);
		return ps.executeUpdate();
	}

	// ---------------------------------------------------------------- nome do aparelho (D8)

	/** Nome do aparelho a partir do User-Agent: "SO · browser", so um deles, ou "Aparelho". Maximo 100. */
	public static String nomeAparelho(String parmUserAgent) {
		if (parmUserAgent == null || parmUserAgent.isBlank()) {
			return "Aparelho";
		}
		String ua = parmUserAgent;
		String so = null;
		// Android antes de Linux (o UA do Android tambem diz Linux)
		if (ua.contains("Android")) {
			so = "Android";
		} else if (ua.contains("iPhone")) {
			so = "iPhone";
		} else if (ua.contains("iPad")) {
			so = "iPad";
		} else if (ua.contains("Windows")) {
			so = "Windows";
		} else if (ua.contains("Macintosh") || ua.contains("Mac OS X")) {
			so = "Mac";
		} else if (ua.contains("Linux")) {
			so = "Linux";
		}
		String browser = null;
		// ordem importa: Edge e Samsung tambem dizem Chrome e Safari; Chrome tambem diz Safari
		if (ua.contains("Edg/") || ua.contains("EdgA/") || ua.contains("EdgiOS/")) {
			browser = "Edge";
		} else if (ua.contains("SamsungBrowser/")) {
			browser = "Samsung Internet";
		} else if (ua.contains("Firefox/") || ua.contains("FxiOS/")) {
			browser = "Firefox";
		} else if (ua.contains("Chrome/") || ua.contains("CriOS/")) {
			browser = "Chrome";
		} else if (ua.contains("Safari/")) {
			browser = "Safari";
		}
		String nome = so != null && browser != null ? so + " · " + browser
				: so != null ? so : browser != null ? browser : "Aparelho";
		return nome.length() > 100 ? nome.substring(0, 100) : nome;
	}

	/**
	 * Self-check do nomeAparelho, sem BD nem testes Maven. Correr com
	 * {@code java -cp target/classes;<slf4j-api.jar>;<webauthn-server-core.jar>;<spring-web.jar>;<spring-core.jar>
	 * sm.core.helper.PasskeyHelper}.
	 */
	public static void main(String[] args) {
		confirma("Android · Chrome", nomeAparelho(
				"Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"));
		confirma("iPhone · Safari", nomeAparelho(
				"Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.2 Mobile/15E148 Safari/604.1"));
		confirma("Windows · Edge", nomeAparelho(
				"Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36 Edg/120.0.0.0"));
		confirma("Mac · Firefox", nomeAparelho(
				"Mozilla/5.0 (Macintosh; Intel Mac OS X 14.2; rv:121.0) Gecko/20100101 Firefox/121.0"));
		confirma("Android · Samsung Internet", nomeAparelho(
				"Mozilla/5.0 (Linux; Android 13; SM-S911B) AppleWebKit/537.36 (KHTML, like Gecko) SamsungBrowser/23.0 Chrome/115.0.0.0 Mobile Safari/537.36"));
		confirma("iPhone · Chrome", nomeAparelho(
				"Mozilla/5.0 (iPhone; CPU iPhone OS 17_2 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) CriOS/120.0.6099.119 Mobile/15E148 Safari/604.1"));
		confirma("Linux · Firefox", nomeAparelho("Mozilla/5.0 (X11; Linux x86_64; rv:121.0) Gecko/20100101 Firefox/121.0"));
		confirma("Aparelho", nomeAparelho(""));
		confirma("Aparelho", nomeAparelho(null));
		confirma("Aparelho", nomeAparelho("curl/8.4.0"));
		System.out.println("PasskeyHelper self-check OK");
	}

	private static void confirma(Object parmEsperado, Object parmObtido) {
		if (!parmEsperado.equals(parmObtido)) {
			throw new IllegalStateException("self-check falhou: esperado [" + parmEsperado + "] obtido [" + parmObtido + "]");
		}
	}
}
