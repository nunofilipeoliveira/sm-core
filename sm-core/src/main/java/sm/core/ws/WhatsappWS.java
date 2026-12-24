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
import sm.core.data.PedidoWhatsappTelemovelData;
import sm.core.data.PedidoWhatsappTesteData;
import sm.core.data.WhatsappConfigData;
import sm.core.data.WhatsappDestinatarioData;
import sm.core.data.WhatsappEnvioData;
import sm.core.helper.AutorizacaoHelper;
import sm.core.helper.WhatsappHelper;
import sm.core.security.AcessoNegadoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;

/**
 * Notificacoes por WhatsApp (desenho notificacoes-whatsapp B6). So o super-utilizador do tenant do token, com 403
 * tambem em modo REPORT. Tenant e utilizador vem sempre da Identidade. Nunca regista o numero escrito no teste.
 */
@RestController
@RequestMapping("/sm")
public class WhatsappWS {

	private static final Logger log = LoggerFactory.getLogger(WhatsappWS.class);

	@Autowired
	private WhatsappHelper whatsappHelper;

	@Autowired
	private AutorizacaoHelper autorizacaoHelper;

	private static int inteiro(String parmValor, String parmMensagem) {
		try {
			return Integer.parseInt(parmValor);
		} catch (NumberFormatException e) {
			throw new PedidoInvalidoException(parmMensagem);
		}
	}

	private Identidade exigeSuperUtilizador(HttpServletRequest parmRequest, String parmTenantId) {
		Identidade identidade = autorizacaoHelper.exigeIdentidade(parmRequest, inteiro(parmTenantId, "Tenant inválido."));
		if (!identidade.isAdmin()) {
			throw new AcessoNegadoException();
		}
		autorizacaoHelper.exigeSuperUtilizador(identidade, parmRequest);
		return identidade;
	}

	private static String json(Object parmValor, String parmMetodo) {
		try {
			return new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(parmValor);
		} catch (JsonProcessingException e) {
			log.error("WhatsappWS | {} | Error End", parmMetodo);
		}
		return "";
	}

	@PutMapping("/getWhatsappConfig/{tenantId}")
	@ResponseBody
	public String getWhatsappConfig(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		log.info("WhatsappWS | getWhatsappConfig | tenant:{} utilizador:{}", identidade.getTenantId(),
				identidade.getIdUtilizador());
		return json(whatsappHelper.getConfig(identidade.getTenantId()), "getWhatsappConfig");
	}

	@PutMapping("/setWhatsappAtivo/{tenantId}")
	@ResponseBody
	public String setWhatsappAtivo(@PathVariable String tenantId,
			@RequestBody(required = false) WhatsappConfigData parmPedido, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		log.info("WhatsappWS | setWhatsappAtivo | tenant:{} utilizador:{} ativo:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), parmPedido.isAtivo());
		return json(whatsappHelper.setAtivo(identidade.getTenantId(), parmPedido.isAtivo(),
				identidade.getIdUtilizador()), "setWhatsappAtivo");
	}

	@PutMapping("/getWhatsappDestinatarios/{tenantId}")
	@ResponseBody
	public String getWhatsappDestinatarios(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		log.info("WhatsappWS | getWhatsappDestinatarios | tenant:{} utilizador:{}", identidade.getTenantId(),
				identidade.getIdUtilizador());
		return json(whatsappHelper.listaDestinatarios(identidade.getTenantId()), "getWhatsappDestinatarios");
	}

	@PutMapping("/addWhatsappDestinatario/{tenantId}")
	@ResponseBody
	public String addWhatsappDestinatario(@PathVariable String tenantId,
			@RequestBody(required = false) WhatsappDestinatarioData parmPedido, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		log.info("WhatsappWS | addWhatsappDestinatario | tenant:{} utilizador:{} tipo:{} idReferencia:{} atleta:{} "
				+ "pai:{} mae:{}", identidade.getTenantId(), identidade.getIdUtilizador(), parmPedido.getTipo(),
				parmPedido.getIdReferencia(), parmPedido.getContactoAtleta(), parmPedido.getContactoPai(),
				parmPedido.getContactoMae());
		return json(whatsappHelper.adicionaDestinatario(identidade, parmPedido.getTipo(), parmPedido.getIdReferencia(),
				parmPedido.getContactoAtleta(), parmPedido.getContactoPai(), parmPedido.getContactoMae()),
				"addWhatsappDestinatario");
	}

	@PutMapping("/removeWhatsappDestinatario/{tenantId}/{idDestinatario}")
	@ResponseBody
	public String removeWhatsappDestinatario(@PathVariable String tenantId, @PathVariable String idDestinatario,
			HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		int id = inteiro(idDestinatario, "Destinatário inválido.");
		log.info("WhatsappWS | removeWhatsappDestinatario | tenant:{} utilizador:{} id:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), id);
		return json(whatsappHelper.removeDestinatario(identidade.getTenantId(), id), "removeWhatsappDestinatario");
	}

	/** v3 A8: opcoes Atleta/Pai/Mae de uma entrada JOGADOR/EQUIPA (so contam contactoAtleta/Pai/Mae). */
	@PutMapping("/setWhatsappContactos/{tenantId}/{idDestinatario}")
	@ResponseBody
	public String setWhatsappContactos(@PathVariable String tenantId, @PathVariable String idDestinatario,
			@RequestBody(required = false) WhatsappDestinatarioData parmPedido, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		int id = inteiro(idDestinatario, "Destinatário inválido.");
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		log.info("WhatsappWS | setWhatsappContactos | tenant:{} utilizador:{} id:{} atleta:{} pai:{} mae:{}",
				identidade.getTenantId(), identidade.getIdUtilizador(), id, parmPedido.getContactoAtleta(),
				parmPedido.getContactoPai(), parmPedido.getContactoMae());
		return json(whatsappHelper.alteraContactos(identidade, id, parmPedido.getContactoAtleta(),
				parmPedido.getContactoPai(), parmPedido.getContactoMae()), "setWhatsappContactos");
	}

	/** v3 A9: membros ativos de uma entrada EQUIPA, com os numeros completos. */
	@PutMapping("/getWhatsappMembrosEquipa/{tenantId}/{idDestinatario}")
	@ResponseBody
	public String getWhatsappMembrosEquipa(@PathVariable String tenantId, @PathVariable String idDestinatario,
			HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		int id = inteiro(idDestinatario, "Destinatário inválido.");
		log.info("WhatsappWS | getWhatsappMembrosEquipa | tenant:{} utilizador:{} id:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), id);
		return json(whatsappHelper.membrosEquipa(identidade.getTenantId(), id), "getWhatsappMembrosEquipa");
	}

	/** v3.1 A11: escolha propria de um atleta numa entrada EQUIPA (so contam contactoAtleta/Pai/Mae). */
	@PutMapping("/setWhatsappContactosMembro/{tenantId}/{idDestinatario}/{idJogador}")
	@ResponseBody
	public String setWhatsappContactosMembro(@PathVariable String tenantId, @PathVariable String idDestinatario,
			@PathVariable String idJogador, @RequestBody(required = false) WhatsappDestinatarioData parmPedido,
			HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		int id = inteiro(idDestinatario, "Destinatário inválido.");
		int jogador = inteiro(idJogador, "Atleta inválido.");
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		log.info("WhatsappWS | setWhatsappContactosMembro | tenant:{} utilizador:{} id:{} jogador:{} atleta:{} pai:{} "
				+ "mae:{}", identidade.getTenantId(), identidade.getIdUtilizador(), id, jogador,
				parmPedido.getContactoAtleta(), parmPedido.getContactoPai(), parmPedido.getContactoMae());
		return json(whatsappHelper.alteraContactosMembro(identidade, id, jogador, parmPedido.getContactoAtleta(),
				parmPedido.getContactoPai(), parmPedido.getContactoMae()), "setWhatsappContactosMembro");
	}

	/** v3.1 A12: "Seguir a equipa" (apaga a escolha propria; idempotente). */
	@PutMapping("/removeWhatsappContactosMembro/{tenantId}/{idDestinatario}/{idJogador}")
	@ResponseBody
	public String removeWhatsappContactosMembro(@PathVariable String tenantId, @PathVariable String idDestinatario,
			@PathVariable String idJogador, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		int id = inteiro(idDestinatario, "Destinatário inválido.");
		int jogador = inteiro(idJogador, "Atleta inválido.");
		log.info("WhatsappWS | removeWhatsappContactosMembro | tenant:{} utilizador:{} id:{} jogador:{}",
				identidade.getTenantId(), identidade.getIdUtilizador(), id, jogador);
		return json(whatsappHelper.removeContactosMembro(identidade.getTenantId(), id, jogador),
				"removeWhatsappContactosMembro");
	}

	/** v3 A10: edita os numeros de uma ficha. Nunca regista o corpo (tem numeros). */
	@PutMapping("/setWhatsappTelemovel/{tenantId}")
	@ResponseBody
	public String setWhatsappTelemovel(@PathVariable String tenantId,
			@RequestBody(required = false) PedidoWhatsappTelemovelData parmPedido, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		log.info("WhatsappWS | setWhatsappTelemovel | tenant:{} utilizador:{} tipo:{} id:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), parmPedido.getTipo(), parmPedido.getId());
		return json(whatsappHelper.editaTelemovel(identidade, parmPedido), "setWhatsappTelemovel");
	}

	@PutMapping("/enviarWhatsappTeste/{tenantId}")
	@ResponseBody
	public String enviarWhatsappTeste(@PathVariable String tenantId,
			@RequestBody(required = false) PedidoWhatsappTesteData parmPedido, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		WhatsappEnvioData resultado = whatsappHelper.enviaTeste(identidade, parmPedido.getNumero());
		log.info("WhatsappWS | enviarWhatsappTeste | tenant:{} utilizador:{} estado:{} numero:{}",
				identidade.getTenantId(), identidade.getIdUtilizador(), resultado.getEstado(),
				resultado.getNumeroMascarado());
		return json(resultado, "enviarWhatsappTeste");
	}

	@PutMapping("/getWhatsappEnvios/{tenantId}")
	@ResponseBody
	public String getWhatsappEnvios(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		log.info("WhatsappWS | getWhatsappEnvios | tenant:{} utilizador:{}", identidade.getTenantId(),
				identidade.getIdUtilizador());
		return json(whatsappHelper.listaEnvios(identidade.getTenantId()), "getWhatsappEnvios");
	}
}
