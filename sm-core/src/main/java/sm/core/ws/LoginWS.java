package sm.core.ws;

import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import sm.core.data.AcessoAtletaData;
import sm.core.data.AssociacaoStaffData;
import sm.core.data.ConviteAtletaData;
import sm.core.data.ConviteStaffData;
import sm.core.data.EscalaoData;
import sm.core.data.HistoricoLoginData;
import sm.core.data.LoginData;
import sm.core.data.TokenData;
import sm.core.data.UnificacaoPedidoData;
import sm.core.data.UnificacaoResultadoData;
import sm.core.data.UtilizadorData;
import sm.core.data.UtilizadorParaAtivarData;
import sm.core.helper.AutorizacaoHelper;
import sm.core.helper.JogadorHelper;
import sm.core.helper.LoginHelper;
import sm.core.helper.UnificacaoJogadorHelper;
import sm.core.security.AcessoNegadoException;
import sm.core.security.ConflitoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;
import sm.core.utils.TokenGenerator;
import sm.core.utils.TokenValidator; // Importando a classe TokenValidator
import sm.core.ws.requesdata.LoginRequest;

@RestController
@RequestMapping("/sm")
public class LoginWS {

	private static final Logger log = LoggerFactory.getLogger(LoginWS.class);
	
	@Autowired
	private LoginHelper loginHelper;

	@Autowired
	private AutorizacaoHelper autorizacaoHelper;

	@Autowired
	private JogadorHelper jogadorHelper;

	@Autowired
	private UnificacaoJogadorHelper unificacaoHelper;

	@Autowired
	private FicheirosWS ficheirosWS;

	/** Perfis que o ADMIN pode criar por createUtilizador. */
	private static final Set<String> PERFIS_STAFF = Set.of("ADMIN", "TREINADOR", "UTILIZADOR");

	@PutMapping("/login")
	@ResponseBody
	public String login(@RequestBody LoginRequest loginRequest) {
		// Faz o login e obtem informação do utilizador

		log.info("login | Start");
		log.info("login | User:" + loginRequest.getUser());

		
		LoginData loginData = loginHelper.Dologin(loginRequest.getUser(), loginRequest.getPwd(),
				loginRequest.getTenant_id());
		if (loginData != null) {
			// o user vem da BD, como no token
			loginData.setSuperUtilizador(autorizacaoHelper.isSuperUtilizador(loginRequest.getTenant_id(),
					loginData.getUser(), loginData.getPerfil()));
		}

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("login | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(loginData);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("login | Error End");
		}

		log.error("login | Error End");
		return "";
	}

	@PutMapping("/updateUserWithEscaloes/{parmUserId}")
	@ResponseBody
	public String updateUserWithEscaloes(@PathVariable String parmUserId, @RequestBody String escaloes) {
		// Faz o login e obtem informação do utilizador

		log.info("updateUserWithEscaloes | Start");
		log.info("updateUserWithEscaloes | parmUserId:" + parmUserId);
		log.info("updateUserWithEscaloes | body:" + escaloes);

		ObjectMapper mapper = new ObjectMapper();
		ArrayList<Integer> escalaoIds = new ArrayList<>();
		try {
			// Lê o JSON como JsonNode
			JsonNode jsonNode = mapper.readTree(escaloes);

			// Acessa o array escalaoIds
			JsonNode escalaoIdsNode = jsonNode.get("escalaoIds");

			// Itera sobre os elementos do array e adiciona ao ArrayList
			if (escalaoIdsNode.isArray()) {
				for (JsonNode idNode : escalaoIdsNode) {
					escalaoIds.add(idNode.asInt());
				}
			}

			
			Boolean retorno = loginHelper.updateUserWithEscaloes(escalaoIds, Integer.parseInt(parmUserId));

			log.info("updateUser WithEscaloes | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(retorno);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("updateUser WithEscaloes | Error End");
		}
		log.error("updateUser WithEscaloes | Error End");
		return "";
	}

	@PutMapping("/updateUser/{parmUserId}")
	@ResponseBody
	public String updateUser(@PathVariable String parmUserId, @RequestBody UtilizadorData parmUtilizadorData,
			HttpServletRequest request) {
		// Faz o login e obtem informação do utilizador

		log.info("updateUser | Start");
		log.info("updateUser | parmUserId:" + parmUserId);

		// Q7: o ADMIN nao retira o seu proprio perfil ADMIN
		Identidade identidade = Identidade.de(request);
		String perfil = parmUtilizadorData.getPerfil();
		if (identidade != null && identidade.getIdUtilizador() == Integer.parseInt(parmUserId)
				&& (perfil == null || !Identidade.PERFIL_ADMIN.equalsIgnoreCase(perfil.trim()))) {
			throw new ConflitoException("Não pode retirar o perfil de administrador à sua própria conta.");
		}

		ObjectMapper mapper = new ObjectMapper();

		try {

			
			Boolean retorno = loginHelper.updateUser(Integer.parseInt(parmUserId), parmUtilizadorData);

			log.info("updateUser| End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(retorno);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("uupdateUser| Error End");
		}
		log.error("updateUser| Error End");
		return "";
	}

	@PutMapping("/isAuthenticated")
	@ResponseBody
	public boolean isAuthenticated(@RequestBody TokenData token) {
		// Verifica se o token é válido

		log.info("isAuthenticated | Start");

		
		return loginHelper.isAuthenticated(token.getToken());
	}

	@PutMapping("/activateuser/{code}")
	@ResponseBody
	public String activateuser(@PathVariable String code) {
		log.info("activateuser | Start");
		log.info("activateuser | code:" + code);

		
		UtilizadorParaAtivarData utilizadorParaAtivarData = loginHelper.getUtilizadorParaAtivarByCode(code);

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("activateuser | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(utilizadorParaAtivarData);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("activateuser | Error End");
		}

		log.error("activateuser | Error End");
		return "";
	}

	@PutMapping("/getcode/{parmCode}")
	@ResponseBody
	public String getCode(@PathVariable String parmCode, HttpServletRequest request) {
		log.info("getCode | Start");
		log.info("getCode | code:" + parmCode);

		// o parametro e o username; o tenant vem do token (E2)
		Identidade identidade = Identidade.de(request);
		if (identidade == null) {
			throw new AcessoNegadoException();
		}
		String code = loginHelper.getCodebyUser(parmCode, identidade.getTenantId());

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("getCode | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(code);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("getCode | Error End");
		}

		log.error("getCode | Error End");
		return "";
	}

	@PutMapping("/getAllUser/{parmTenantId}")
	@ResponseBody
	public String getAllUser(@PathVariable String parmTenantId) {
		log.info("getAllUser | Start");
		log.info("getAllUser | parmTenantId:" + parmTenantId);

		
		ArrayList<UtilizadorData> utilizadores = loginHelper.getAllUser(Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("getAllUser | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(utilizadores);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("getAllUser | Error End");
		}

		log.error("getAllUser | Error End");
		return "";
	}

	@PutMapping("/getAllUserWait/{parmTenantId}")
	@ResponseBody
	public String getAllUserWait(@PathVariable String parmTenantId) {
		log.info("getAllUserWait | Start");
		log.info("getAllUserWait | parmTenantId:" + parmTenantId);

		
		ArrayList<UtilizadorParaAtivarData> utilizadores = loginHelper.getAllUserWait(Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("getAllUserWait | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(utilizadores);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("getAllUserWait | Error End");
		}

		log.error("getAllUserWait | Error End");
		return "";
	}

	@PutMapping("/getEscaloesByUser/{parmUserId}")
	@ResponseBody
	public String getEscaloesByUser(@PathVariable String parmUserId) {
		log.info("getEscaloesByUser | Start");
		log.info("getEscaloesByUser | parmTenantId:" + parmUserId);

		
		ArrayList<EscalaoData> escaloes = loginHelper.getEscaloesByUser(Integer.parseInt(parmUserId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("getEscaloesByUser | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(escaloes);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("getEscaloesByUser | Error End");
		}

		log.error("getEscaloesByUser | Error End");
		return "";
	}

	@PutMapping("/getUser/{parmUserId}/{parmTenantId}")
	@ResponseBody
	public String getUser(@PathVariable String parmUserId, @PathVariable String parmTenantId) {
		log.info("getUser | Start");
		log.info("getUser | parmUserId:" + parmUserId);
		log.info("getUser | parmTenantId:" + parmTenantId);

		
		UtilizadorData utilizador = loginHelper.getUser(Integer.parseInt(parmUserId), Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("getUser | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(utilizador);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("getUser | Error End");
		}

		log.error("getUser | Error End");
		return "";
	}
	
	
	@PutMapping("/enableUser/{parmUserId}")
	@ResponseBody
	public String enableUser(@PathVariable String parmUserId) {
		log.info("enableUser | Start");
		log.info("enableUser | parmUserId:" + parmUserId);
	

		
		Boolean resultado= loginHelper.enableUser(Integer.parseInt(parmUserId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("enableUser | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("enableUser | Error End");
		}

		log.error("enableUser | Error End");
		return "";
	}
	
	
	@PutMapping("/resetPWD/{parmUserId}")
	@ResponseBody
	public String resetPWD(@PathVariable String parmUserId) {
		log.info("resetPWD | Start");
		log.info("resetPWD | parmUserId:" + parmUserId);
	

		
		Boolean resultado= loginHelper.resetPWD(Integer.parseInt(parmUserId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("resetPWD | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("resetPWD | Error End");
		}

		log.error("resetPWD | Error End");
		return "";
	}
	
	
	
	@PutMapping("/disableUser/{parmUserId}")
	@ResponseBody
	public String disableUser(@PathVariable String parmUserId, HttpServletRequest request) {
		log.info("disableUser | Start");
		log.info("disableUser | parmUserId:" + parmUserId);

		// Q7: o ADMIN nao desativa a sua propria conta
		Identidade identidade = Identidade.de(request);
		if (identidade != null && identidade.getIdUtilizador() == Integer.parseInt(parmUserId)) {
			throw new ConflitoException("Não pode desativar a sua própria conta.");
		}
	

		
		Boolean resultado= loginHelper.disableUser(Integer.parseInt(parmUserId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("disableUser | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("disableUser | Error End");
		}

		log.error("disableUser | Error End");
		return "";
	}
	
	
	
	@PutMapping("/getUserByUserName/{parmUserName}/{parmTenantId}")
	@ResponseBody
	public String getUserByUserName(@PathVariable String parmUserName, @PathVariable String parmTenantId) {
		log.info("getUser | Start");
		log.info("getUser | parmUserId:" + parmUserName);
		log.info("getUser | parmTenantId:" + parmTenantId);

		
		UtilizadorData utilizador = loginHelper.getUserByUserName(parmUserName, Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("getUser | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(utilizador);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("getUser | Error End");
		}

		log.error("getUser | Error End");
		return "";
	}

	@PutMapping("/createuser/{parmTenantId}")
	@ResponseBody
	public String createUser(@RequestBody LoginData parmLoginData, @PathVariable String parmTenantId) {
		boolean resultado = false;
		log.info("LoginWS | createUser  | Start");
		log.info("LoginWS | createUser  | user:" + parmLoginData.getUser());

		
		resultado = loginHelper.createUtilizador(parmLoginData, Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | createUser  | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | createUser  | Error End");
		}

		return "";
	}

	@PutMapping("/createUtilizador/{parmTenantId}")
	@ResponseBody
	public String createUtilizador(@PathVariable String parmTenantId,
			@RequestBody UtilizadorParaAtivarData parmUtilizadorData) {
		String codigoGeradoUtilizador = "";
		log.info("LoginWS | createUtilizador  | Start");
		log.info("LoginWS | createUtilizador  | user:" + parmUtilizadorData.getUser());

		// ATLETA so por convite (convidarAtleta); perfil nulo e tratado como UTILIZADOR
		String perfil = parmUtilizadorData.getPerfil();
		if (perfil != null && !perfil.isBlank()
				&& !PERFIS_STAFF.contains(perfil.trim().toUpperCase())) {
			throw new PedidoInvalidoException("Perfil inválido: " + perfil);
		}

		codigoGeradoUtilizador = loginHelper.createUtilizadorParaAtivar(parmUtilizadorData,
				Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | createUtilizador  | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(codigoGeradoUtilizador);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | createUtilizador  | Error End");
		}

		return "";
	}

	@PutMapping("/reenviarEmailAtivacao/{parmTenantId}")
	@ResponseBody
	public String reenviarEmailAtivacao(@PathVariable String parmTenantId,
			@RequestBody UtilizadorParaAtivarData parmUtilizadorData) {
		String codigoGeradoUtilizador = "";
		log.info("LoginWS | reenviarEmailAtivacao  | Start");
		log.info("LoginWS | reenviarEmailAtivacao  | user:" + parmUtilizadorData.getUser());

		
		codigoGeradoUtilizador = loginHelper.reenviarEmailAtivacao(parmUtilizadorData, Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | reenviarEmailAtivacao  | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(codigoGeradoUtilizador);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | reenviarEmailAtivacao  | Error End");
		}

		return "";
	}

	@PutMapping("/helloworld")
	public String helloWorld() {
		Timestamp timestamp; // 2021-03-24 16:34:26.666
		timestamp = new Timestamp(System.currentTimeMillis());
		log.info("HelloWorld:" + timestamp);

		return "Hello World - SM";
	}

	@PutMapping("/gethistoricoLogins")
	public String getHistoricoLogins() {
		log.info("getHistoricoLogins | Start");
		ArrayList<HistoricoLoginData> listaHistorico;

		
		listaHistorico = loginHelper.getHistoricoLogins();

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("getHistoricoLogins | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(listaHistorico);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("getHistoricoLogins | Error End");
		}

		log.error("getHistoricoLogins | Error End");
		return "";
	}

	@PutMapping("/extendSession")
	@ResponseBody
	public TokenData extendSession(@RequestBody TokenData tokenData) {
		log.info("extendSession | Start");

		TokenData newTokenData = new TokenData();

		// so tokens v2 expirados ha pouco; o utilizador e revalidado na BD (E6)
		Identidade identidadeToken = TokenValidator
				.identidadeDe(TokenValidator.getClaimsExpiradasRecentes(tokenData.getToken()));
		if (identidadeToken == null) {
			log.info("extendSession | Token nao renovavel");
			return newTokenData; // Retorna vazio se não for possível estender a sessão
		}

		Identidade identidade = loginHelper.carregaIdentidadeAtiva(identidadeToken.getIdUtilizador());
		if (identidade == null || identidade.getTenantId() != identidadeToken.getTenantId()) {
			log.info("extendSession | Utilizador inativo ou sem acesso: " + identidadeToken.getUser());
			return newTokenData;
		}

		newTokenData.setToken(TokenGenerator.generateToken(identidade));
		log.info("extendSession | New token generated");
		return newTokenData; // Retorna o novo token
	}

	@PutMapping("/convidarAtleta/{parmTenantId}")
	@ResponseBody
	public String convidarAtleta(@PathVariable String parmTenantId, @RequestBody ConviteAtletaData parmConvite) {
		log.info("LoginWS | convidarAtleta | Start");
		log.info("LoginWS | convidarAtleta | idJogador:" + parmConvite.getIdJogador());

		String codigo = loginHelper.convidarAtleta(parmConvite, Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | convidarAtleta | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(codigo);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | convidarAtleta | Error End");
		}

		return "";
	}

	@PutMapping("/getAcessoAtleta/{idJogador}/{parmTenantId}")
	@ResponseBody
	public String getAcessoAtleta(@PathVariable String idJogador, @PathVariable String parmTenantId) {
		log.info("LoginWS | getAcessoAtleta | Start");
		log.info("LoginWS | getAcessoAtleta | idJogador:" + idJogador);

		AcessoAtletaData acesso = loginHelper.getAcessoAtleta(Integer.parseInt(idJogador),
				Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | getAcessoAtleta | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(acesso);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | getAcessoAtleta | Error End");
		}

		return "";
	}

	@PutMapping("/getAcessoAtletas/{parmTenantId}")
	@ResponseBody
	public String getAcessoAtletas(@PathVariable String parmTenantId) {
		log.info("LoginWS | getAcessoAtletas | Start");

		ArrayList<AcessoAtletaData> acessos = loginHelper.getAcessoAtletas(Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | getAcessoAtletas | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(acessos);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | getAcessoAtletas | Error End");
		}

		return "";
	}

	// ---------------------------------------------------------------- atletas: ativar, desativar, unificar

	@PutMapping("/getAtletasAdmin/{parmTenantId}")
	@ResponseBody
	public String getAtletasAdmin(@PathVariable String parmTenantId, HttpServletRequest request) {
		int tenantId = Integer.parseInt(parmTenantId);
		exigeAdmin(request, tenantId);
		return json(loginHelper.getAtletasAdmin(tenantId), "getAtletasAdmin");
	}

	@PutMapping("/previewDesativarJogador/{idJogador}/{parmTenantId}")
	@ResponseBody
	public String previewDesativarJogador(@PathVariable String idJogador, @PathVariable String parmTenantId,
			HttpServletRequest request) {
		int tenantId = Integer.parseInt(parmTenantId);
		exigeAdmin(request, tenantId);
		return json(jogadorHelper.previewDesativar(Integer.parseInt(idJogador), tenantId), "previewDesativarJogador");
	}

	@PutMapping("/desativarJogador/{idJogador}/{parmTenantId}")
	@ResponseBody
	public String desativarJogador(@PathVariable String idJogador, @PathVariable String parmTenantId,
			HttpServletRequest request) {
		return mudaEstadoJogador(idJogador, parmTenantId, "0", request, "desativarJogador");
	}

	@PutMapping("/reativarJogador/{idJogador}/{parmTenantId}")
	@ResponseBody
	public String reativarJogador(@PathVariable String idJogador, @PathVariable String parmTenantId,
			HttpServletRequest request) {
		return mudaEstadoJogador(idJogador, parmTenantId, "1", request, "reativarJogador");
	}

	private String mudaEstadoJogador(String idJogador, String parmTenantId, String novo, HttpServletRequest request,
			String metodo) {
		int tenantId = Integer.parseInt(parmTenantId);
		Identidade admin = exigeAdmin(request, tenantId);
		Map<String, Object> r = jogadorHelper.mudaEstado(Integer.parseInt(idJogador), tenantId, novo,
				admin.getIdUtilizador());
		if (r != null) {
			log.info("LoginWS | " + metodo + " | AUDITORIA | admin=" + admin.getIdUtilizador() + " tenant=" + tenantId
					+ " jogador=" + idJogador + " estado=" + novo + " convitesCancelados=" + r.get("convitesCancelados"));
		}
		return json(r, metodo);
	}

	@PutMapping("/previewUnificarJogadores/{idPrincipal}/{idSecundario}/{parmTenantId}")
	@ResponseBody
	public String previewUnificarJogadores(@PathVariable String idPrincipal, @PathVariable String idSecundario,
			@PathVariable String parmTenantId, HttpServletRequest request) {
		int tenantId = Integer.parseInt(parmTenantId);
		exigeAdmin(request, tenantId);
		return json(unificacaoHelper.preview(Integer.parseInt(idPrincipal), Integer.parseInt(idSecundario), tenantId),
				"previewUnificarJogadores");
	}

	@PutMapping("/unificarJogadores/{idPrincipal}/{idSecundario}/{parmTenantId}")
	@ResponseBody
	public String unificarJogadores(@PathVariable String idPrincipal, @PathVariable String idSecundario,
			@PathVariable String parmTenantId, @RequestBody UnificacaoPedidoData pedido, HttpServletRequest request) {
		int tenantId = Integer.parseInt(parmTenantId);
		Identidade admin = exigeAdmin(request, tenantId);
		int a = Integer.parseInt(idPrincipal);
		int b = Integer.parseInt(idSecundario);
		UnificacaoResultadoData r = unificacaoHelper.unifica(a, b, pedido, tenantId, admin.getIdUtilizador());
		if (r != null) {
			// depois do commit: uma falha na foto nao desfaz a unificacao (R20)
			r.avisoFoto = ficheirosWS.copiaFotoJogador(tenantId, b, a);
			log.info("LoginWS | unificarJogadores | AUDITORIA | admin=" + admin.getIdUtilizador() + " tenant="
					+ tenantId + " principal=" + a + " secundario=" + b);
		}
		return json(r, "unificarJogadores");
	}

	/** ADMIN do tenant, em qualquer modo (alem da regra admin da matriz). */
	private Identidade exigeAdmin(HttpServletRequest parmRequest, int parmTenantId) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(parmRequest, parmTenantId);
		if (!identidade.isAdmin()) {
			throw new AcessoNegadoException();
		}
		return identidade;
	}

	private String json(Object parmValor, String parmMetodo) {
		try {
			return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(parmValor);
		} catch (JsonProcessingException e) {
			log.error("LoginWS | " + parmMetodo + " | Error End", e);
			return "";
		}
	}

	@PutMapping("/getFichasStaffAssociaveis/{parmTenantId}")
	@ResponseBody
	public String getFichasStaffAssociaveis(@PathVariable String parmTenantId, HttpServletRequest request) {
		int tenantId = Integer.parseInt(parmTenantId);
		exigeAdmin(request, tenantId);
		return json(loginHelper.getFichasStaffAssociaveis(tenantId), "getFichasStaffAssociaveis");
	}

	@PutMapping("/previewAssociarContaStaff/{idStaff}/{idUtilizador}/{parmTenantId}")
	@ResponseBody
	public String previewAssociarContaStaff(@PathVariable String idStaff, @PathVariable String idUtilizador,
			@PathVariable String parmTenantId, HttpServletRequest request) {
		int tenantId = Integer.parseInt(parmTenantId);
		exigeAdmin(request, tenantId);
		return json(loginHelper.previewAssociarContaStaff(Integer.parseInt(idStaff), Integer.parseInt(idUtilizador),
				tenantId), "previewAssociarContaStaff");
	}

	@PutMapping("/associarContaStaff/{idStaff}/{idUtilizador}/{parmTenantId}")
	@ResponseBody
	public String associarContaStaff(@PathVariable String idStaff, @PathVariable String idUtilizador,
			@PathVariable String parmTenantId, HttpServletRequest request) {
		int tenantId = Integer.parseInt(parmTenantId);
		Identidade admin = exigeAdmin(request, tenantId);
		AssociacaoStaffData r = loginHelper.associarContaStaff(Integer.parseInt(idStaff),
				Integer.parseInt(idUtilizador), tenantId);
		if (r != null) {
			log.info("LoginWS | associarContaStaff | AUDITORIA | admin=" + admin.getIdUtilizador() + " tenant="
					+ tenantId + " conta=" + idUtilizador + " staff=" + idStaff + " perfil=" + r.perfilAntes + "->"
					+ r.perfilDepois);
		}
		return json(r, "associarContaStaff");
	}

	@PutMapping("/desassociarContaStaff/{idUtilizador}/{parmTenantId}")
	@ResponseBody
	public String desassociarContaStaff(@PathVariable String idUtilizador, @PathVariable String parmTenantId,
			HttpServletRequest request) {
		int tenantId = Integer.parseInt(parmTenantId);
		Identidade admin = exigeAdmin(request, tenantId);
		AssociacaoStaffData r = loginHelper.desassociarContaStaff(Integer.parseInt(idUtilizador), tenantId);
		if (r != null) {
			log.info("LoginWS | desassociarContaStaff | AUDITORIA | admin=" + admin.getIdUtilizador() + " tenant="
					+ tenantId + " conta=" + idUtilizador + " staff=" + r.idStaff + " perfil=" + r.perfilAntes + "->"
					+ r.perfilDepois);
		}
		return json(r, "desassociarContaStaff");
	}

	@PutMapping("/convidarStaff/{parmTenantId}")
	@ResponseBody
	public String convidarStaff(@PathVariable String parmTenantId, @RequestBody ConviteStaffData parmConvite,
			HttpServletRequest request) {
		log.info("LoginWS | convidarStaff | Start");
		log.info("LoginWS | convidarStaff | idStaff:" + parmConvite.getIdStaff());

		int tenantId = Integer.parseInt(parmTenantId);
		exigeAdmin(request, tenantId);
		String codigo = loginHelper.convidarStaff(parmConvite, tenantId);

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | convidarStaff | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(codigo);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | convidarStaff | Error End");
		}

		return "";
	}

	@PutMapping("/getAcessoStaff/{idStaff}/{parmTenantId}")
	@ResponseBody
	public String getAcessoStaff(@PathVariable String idStaff, @PathVariable String parmTenantId,
			HttpServletRequest request) {
		log.info("LoginWS | getAcessoStaff | Start");
		log.info("LoginWS | getAcessoStaff | idStaff:" + idStaff);

		int tenantId = Integer.parseInt(parmTenantId);
		exigeAdmin(request, tenantId);
		AcessoAtletaData acesso = loginHelper.getAcessoStaff(Integer.parseInt(idStaff), tenantId);

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | getAcessoStaff | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(acesso);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | getAcessoStaff | Error End");
		}

		return "";
	}

	@PutMapping("/getAcessoStaffs/{parmTenantId}")
	@ResponseBody
	public String getAcessoStaffs(@PathVariable String parmTenantId, HttpServletRequest request) {
		log.info("LoginWS | getAcessoStaffs | Start");

		int tenantId = Integer.parseInt(parmTenantId);
		exigeAdmin(request, tenantId);
		ArrayList<AcessoAtletaData> acessos = loginHelper.getAcessoStaffs(tenantId);

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | getAcessoStaffs | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(acessos);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | getAcessoStaffs | Error End");
		}

		return "";
	}

	@PutMapping("/cancelarConvite/{parmTenantId}")
	@ResponseBody
	public String cancelarConvite(@PathVariable String parmTenantId,
			@RequestBody UtilizadorParaAtivarData parmUtilizadorData) {
		log.info("LoginWS | cancelarConvite | Start");
		log.info("LoginWS | cancelarConvite | user:" + parmUtilizadorData.getUser());

		boolean resultado = loginHelper.cancelarConvite(parmUtilizadorData.getUser(), Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | cancelarConvite | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(resultado);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | cancelarConvite | Error End");
		}

		return "";
	}

	@PutMapping("/reenviarConvite/{parmTenantId}")
	@ResponseBody
	public String reenviarConvite(@PathVariable String parmTenantId,
			@RequestBody UtilizadorParaAtivarData parmUtilizadorData) {
		log.info("LoginWS | reenviarConvite | Start");
		log.info("LoginWS | reenviarConvite | user:" + parmUtilizadorData.getUser());

		String mensagem = loginHelper.reenviarConvite(parmUtilizadorData, Integer.parseInt(parmTenantId));

		ObjectMapper mapper = new ObjectMapper();

		try {
			log.info("LoginWS | reenviarConvite | End");
			return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(mensagem);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("LoginWS | reenviarConvite | Error End");
		}

		return "";
	}
}
