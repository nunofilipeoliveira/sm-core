package sm.core.ws;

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
import sm.core.data.PermissaoPerfilData;
import sm.core.helper.AutorizacaoHelper;
import sm.core.helper.PermissaoHelper;
import sm.core.security.AcessoNegadoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;

/**
 * Permissoes configuraveis por perfil e por clube (gestao-perfis). Identidade e tenant do
 * token verificados sempre (REPORT e ENFORCE); so o ADMIN do proprio tenant ve a gestao e
 * altera. O tenant e o utilizador gravados vem sempre do token.
 */
@RestController
@RequestMapping("/sm")
public class PermissaoWS {

	private static final Logger log = LoggerFactory.getLogger(PermissaoWS.class);

	@Autowired
	private PermissaoHelper permissaoHelper;

	@Autowired
	private AutorizacaoHelper autorizacaoHelper;

	private static int tenant(String parmTenantId) {
		try {
			return Integer.parseInt(parmTenantId);
		} catch (NumberFormatException e) {
			throw new PedidoInvalidoException("Tenant inválido.");
		}
	}

	private Identidade exigeAdmin(HttpServletRequest parmRequest, String parmTenantId) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(parmRequest, tenant(parmTenantId));
		if (!identidade.isAdmin()) {
			throw new AcessoNegadoException();
		}
		return identidade;
	}

	private static String json(Object parmValor, String parmMetodo) {
		try {
			return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(parmValor);
		} catch (JsonProcessingException e) {
			e.printStackTrace();
			log.error("PermissaoWS | {} | Error End", parmMetodo);
		}
		return "";
	}

	@PutMapping("/getPermissoes/{tenantId}")
	@ResponseBody
	public String getPermissoes(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(request, tenant(tenantId));
		log.info("PermissaoWS | getPermissoes | tenant:{} perfil:{}", identidade.getTenantId(), identidade.getPerfil());
		return json(permissaoHelper.getPermissoes(identidade), "getPermissoes");
	}

	@PutMapping("/getPermissoesAdmin/{tenantId}")
	@ResponseBody
	public String getPermissoesAdmin(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = exigeAdmin(request, tenantId);
		log.info("PermissaoWS | getPermissoesAdmin | tenant:{}", identidade.getTenantId());
		return json(permissaoHelper.getPermissoesAdmin(identidade.getTenantId()), "getPermissoesAdmin");
	}

	@PutMapping("/setPermissoesPerfil/{tenantId}")
	@ResponseBody
	public String setPermissoesPerfil(@PathVariable String tenantId, @RequestBody(required = false) PermissaoPerfilData parmPerfil,
			HttpServletRequest request) {
		Identidade identidade = exigeAdmin(request, tenantId);
		if (parmPerfil == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		log.info("PermissaoWS | setPermissoesPerfil | tenant:{} perfil:{} utilizador:{}", identidade.getTenantId(),
				parmPerfil.getPerfil(), identidade.getIdUtilizador());
		return json(permissaoHelper.setPermissoesPerfil(identidade.getTenantId(), parmPerfil.getPerfil(),
				parmPerfil.getPermissoes(), identidade.getIdUtilizador()), "setPermissoesPerfil");
	}

	@PutMapping("/reporPermissoesPerfil/{tenantId}")
	@ResponseBody
	public String reporPermissoesPerfil(@PathVariable String tenantId,
			@RequestBody(required = false) PermissaoPerfilData parmPerfil, HttpServletRequest request) {
		Identidade identidade = exigeAdmin(request, tenantId);
		if (parmPerfil == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		log.info("PermissaoWS | reporPermissoesPerfil | tenant:{} perfil:{} utilizador:{}", identidade.getTenantId(),
				parmPerfil.getPerfil(), identidade.getIdUtilizador());
		return json(permissaoHelper.reporPerfil(identidade.getTenantId(), parmPerfil.getPerfil(),
				identidade.getIdUtilizador()), "reporPermissoesPerfil");
	}
}
