package sm.core.ws;

import java.util.ArrayList;
import java.util.Map;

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
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import sm.core.data.LoginData;
import sm.core.data.PasskeyData;
import sm.core.data.PasskeyVerificacaoData;
import sm.core.helper.AutorizacaoHelper;
import sm.core.helper.LoginHelper;
import sm.core.helper.PasskeyHelper;
import sm.core.security.AcessoNegadoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;
import sm.core.security.TipoRecurso;

/**
 * Entrada com impressao digital (passkeys, desenho login-impressao-digital B10). As entradaPasskey* sao publicas;
 * as restantes exigem sempre identidade e tenant do token (REPORT e ENFORCE) e, nas de ADMIN, o perfil e a conta
 * do tenant. A conta vem sempre do token, nunca do pedido. Logs so com ids internos.
 */
@RestController
@RequestMapping("/sm")
public class PasskeyWS {

	private static final Logger log = LoggerFactory.getLogger(PasskeyWS.class);

	@Autowired
	private PasskeyHelper passkeyHelper;

	@Autowired
	private LoginHelper loginHelper;

	@Autowired
	private AutorizacaoHelper autorizacaoHelper;

	private static int tenant(String parmTenantId) {
		return inteiro(parmTenantId, "Tenant inválido.");
	}

	private static int inteiro(String parmValor, String parmMensagem) {
		try {
			return Integer.parseInt(parmValor);
		} catch (NumberFormatException e) {
			throw new PedidoInvalidoException(parmMensagem);
		}
	}

	/** ADMIN do tenant e conta do tenant, sempre (tambem em REPORT). */
	private Identidade exigeAdminDaConta(HttpServletRequest parmRequest, String parmTenantId, int parmIdUtilizador) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(parmRequest, tenant(parmTenantId));
		if (!identidade.isAdmin()
				|| !autorizacaoHelper.pertenceAoTenant(TipoRecurso.UTILIZADOR, parmIdUtilizador, identidade.getTenantId())) {
			throw new AcessoNegadoException();
		}
		return identidade;
	}

	private static String json(Object parmValor, String parmMetodo) {
		try {
			return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(parmValor);
		} catch (JsonProcessingException e) {
			log.error("PasskeyWS | {} | Error End", parmMetodo);
		}
		return "";
	}

	// ---------------------------------------------------------------- publicas

	@PutMapping("/entradaPasskeyDisponivel/{tenantId}")
	@ResponseBody
	public String entradaPasskeyDisponivel(@PathVariable String tenantId) {
		boolean disponivel;
		try {
			disponivel = passkeyHelper.disponivel(Integer.parseInt(tenantId));
		} catch (NumberFormatException e) {
			disponivel = false;
		}
		return json(Map.of("disponivel", disponivel), "entradaPasskeyDisponivel");
	}

	@PutMapping("/entradaPasskeyDesafio/{tenantId}")
	@ResponseBody
	public String entradaPasskeyDesafio(@PathVariable String tenantId) {
		int tenant = inteiro(tenantId, PasskeyHelper.MSG_INDISPONIVEL);
		return json(passkeyHelper.iniciaEntrada(tenant), "entradaPasskeyDesafio");
	}

	/** Igual a /sm/login: o LoginData, ou null em qualquer recusa (resposta generica). */
	@PutMapping("/entradaPasskeyVerificar/{tenantId}")
	@ResponseBody
	public String entradaPasskeyVerificar(@PathVariable String tenantId,
			@RequestBody(required = false) PasskeyVerificacaoData parmPedido) {
		int tenant;
		try {
			tenant = Integer.parseInt(tenantId);
		} catch (NumberFormatException e) {
			return json(null, "entradaPasskeyVerificar");
		}
		PasskeyHelper.Entrada entrada = passkeyHelper.verificaEntrada(tenant, parmPedido);
		LoginData loginData = entrada == null ? null : loginHelper.entradaPasskey(entrada.idUtilizador(), tenant);
		if (loginData != null) {
			passkeyHelper.marcaUso(entrada.idPasskey());
			log.info("PasskeyWS | entradaPasskeyVerificar | tenant={} conta={} passkey={}", tenant,
					entrada.idUtilizador(), entrada.idPasskey());
		} else {
			log.info("PasskeyWS | entradaPasskeyVerificar | tenant={} recusada", tenant);
		}
		return json(loginData, "entradaPasskeyVerificar");
	}

	// ---------------------------------------------------------------- propria conta

	@PutMapping("/registoPasskeyDesafio/{tenantId}")
	@ResponseBody
	public String registoPasskeyDesafio(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(request, tenant(tenantId));
		return json(passkeyHelper.iniciaRegisto(identidade), "registoPasskeyDesafio");
	}

	@PutMapping("/registoPasskeyVerificar/{tenantId}")
	@ResponseBody
	public String registoPasskeyVerificar(@PathVariable String tenantId,
			@RequestBody(required = false) PasskeyVerificacaoData parmPedido, HttpServletRequest request) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(request, tenant(tenantId));
		PasskeyData passkey = passkeyHelper.concluiRegisto(identidade, parmPedido, request.getHeader("User-Agent"));
		log.info("PasskeyWS | registoPasskeyVerificar | AUDITORIA | tenant={} conta={} por={} passkey={} acao=ATIVAR",
				identidade.getTenantId(), identidade.getIdUtilizador(), identidade.getIdUtilizador(), passkey.getId());
		return json(passkey, "registoPasskeyVerificar");
	}

	@PutMapping("/getMinhasPasskeys/{tenantId}")
	@ResponseBody
	public String getMinhasPasskeys(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(request, tenant(tenantId));
		return json(passkeyHelper.lista(identidade.getIdUtilizador()), "getMinhasPasskeys");
	}

	@PutMapping("/removeMinhaPasskey/{tenantId}/{idPasskey}")
	@ResponseBody
	public String removeMinhaPasskey(@PathVariable String tenantId, @PathVariable String idPasskey,
			HttpServletRequest request) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(request, tenant(tenantId));
		int id = inteiro(idPasskey, PasskeyHelper.MSG_NAO_ENCONTRADO);
		passkeyHelper.removeDaConta(identidade.getIdUtilizador(), id);
		log.info("PasskeyWS | removeMinhaPasskey | AUDITORIA | tenant={} conta={} por={} passkey={} acao=REMOVER",
				identidade.getTenantId(), identidade.getIdUtilizador(), identidade.getIdUtilizador(), id);
		return json(passkeyHelper.lista(identidade.getIdUtilizador()), "removeMinhaPasskey");
	}

	// ---------------------------------------------------------------- ADMIN

	@PutMapping("/getPasskeysUtilizador/{parmUserId}/{parmTenantId}")
	@ResponseBody
	public String getPasskeysUtilizador(@PathVariable String parmUserId, @PathVariable String parmTenantId,
			HttpServletRequest request) {
		int idUtilizador = inteiro(parmUserId, "Utilizador inválido.");
		Identidade identidade = exigeAdminDaConta(request, parmTenantId, idUtilizador);
		return json(passkeyHelper.listaDoTenant(idUtilizador, identidade.getTenantId()), "getPasskeysUtilizador");
	}

	@PutMapping("/removePasskeyUtilizador/{parmUserId}/{idPasskey}/{parmTenantId}")
	@ResponseBody
	public String removePasskeyUtilizador(@PathVariable String parmUserId, @PathVariable String idPasskey,
			@PathVariable String parmTenantId, HttpServletRequest request) {
		int idUtilizador = inteiro(parmUserId, "Utilizador inválido.");
		Identidade identidade = exigeAdminDaConta(request, parmTenantId, idUtilizador);
		int id = inteiro(idPasskey, PasskeyHelper.MSG_NAO_ENCONTRADO);
		passkeyHelper.removeDoTenant(idUtilizador, id, identidade.getTenantId());
		log.info("PasskeyWS | removePasskeyUtilizador | AUDITORIA | tenant={} conta={} por={} passkey={} acao=REMOVER_ADMIN",
				identidade.getTenantId(), idUtilizador, identidade.getIdUtilizador(), id);
		return json(passkeyHelper.listaDoTenant(idUtilizador, identidade.getTenantId()), "removePasskeyUtilizador");
	}

	@PutMapping("/removeTodasPasskeysUtilizador/{parmUserId}/{parmTenantId}")
	@ResponseBody
	public String removeTodasPasskeysUtilizador(@PathVariable String parmUserId, @PathVariable String parmTenantId,
			HttpServletRequest request) {
		int idUtilizador = inteiro(parmUserId, "Utilizador inválido.");
		Identidade identidade = exigeAdminDaConta(request, parmTenantId, idUtilizador);
		int removidas = passkeyHelper.removeTodasDoTenant(idUtilizador, identidade.getTenantId());
		log.info("PasskeyWS | removeTodasPasskeysUtilizador | AUDITORIA | tenant={} conta={} por={} acao=REMOVER_TODAS_ADMIN n={}",
				identidade.getTenantId(), idUtilizador, identidade.getIdUtilizador(), removidas);
		return json(new ArrayList<PasskeyData>(), "removeTodasPasskeysUtilizador");
	}
}
