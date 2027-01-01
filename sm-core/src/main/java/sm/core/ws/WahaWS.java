package sm.core.ws;

import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import sm.core.config.WahaProperties;
import sm.core.data.PedidoWahaReenvioData;
import sm.core.data.PedidoWahaSessaoData;
import sm.core.data.PedidoWahaTesteData;
import sm.core.data.PedidoWahaTipoData;
import sm.core.data.WahaConfigData;
import sm.core.data.WahaEnvioData;
import sm.core.data.WahaNotificacoesData;
import sm.core.data.WahaReenvioData;
import sm.core.data.WahaTipoData;
import sm.core.data.WahaEstadoData;
import sm.core.data.WahaSessaoData;
import sm.core.data.WahaTesteData;
import sm.core.helper.AutorizacaoHelper;
import sm.core.helper.WahaFormato;
import sm.core.helper.WahaHelper;
import sm.core.helper.WahaNotificacaoHelper;
import sm.core.security.AcessoNegadoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;

/**
 * WhatsApp pela WAHA (desenho whatsapp-waha B5). W1-W7: so o super-utilizador do tenant do token, com 403 tambem em
 * modo REPORT; tenant e utilizador vem sempre da Identidade. /wahaWebhook e publica e autenticada por HMAC. Nunca
 * regista numeros, texto, QR, codigo nem o corpo do webhook.
 */
@RestController
@RequestMapping("/sm")
public class WahaWS {

	private static final Logger log = LoggerFactory.getLogger(WahaWS.class);

	/** Ultimo aviso de assinatura invalida (no maximo um por minuto). */
	private final AtomicLong ultimoAviso = new AtomicLong();

	@Autowired
	private WahaHelper wahaHelper;

	@Autowired
	private WahaNotificacaoHelper wahaNotificacaoHelper;

	@Autowired
	private WahaProperties props;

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
			log.error("WahaWS | {} | Error End", parmMetodo);
		}
		return "";
	}

	@PutMapping("/getWahaEstado/{tenantId}")
	@ResponseBody
	public String getWahaEstado(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		WahaEstadoData resultado = wahaHelper.estado(identidade.getTenantId());
		log.info("WahaWS | getWahaEstado | tenant:{} utilizador:{} estado:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), resultado.getServidor());
		return json(resultado, "getWahaEstado");
	}

	@PutMapping("/addWahaSessao/{tenantId}")
	@ResponseBody
	public String addWahaSessao(@PathVariable String tenantId,
			@RequestBody(required = false) PedidoWahaSessaoData parmPedido, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		WahaSessaoData resultado = wahaHelper.adiciona(identidade, parmPedido.getNumero());
		log.info("WahaWS | addWahaSessao | tenant:{} utilizador:{} sessao:{} estado:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), resultado.getId(), resultado.getEstado());
		return json(resultado, "addWahaSessao");
	}

	@PutMapping("/getWahaEmparelhamento/{tenantId}/{idSessao}")
	@ResponseBody
	public String getWahaEmparelhamento(@PathVariable String tenantId, @PathVariable String idSessao,
			HttpServletRequest request, HttpServletResponse response) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		int id = inteiro(idSessao, "Sessão inválida.");
		response.setHeader("Cache-Control", "no-store");
		WahaSessaoData resultado = wahaHelper.emparelhamento(identidade.getTenantId(), id);
		log.info("WahaWS | getWahaEmparelhamento | tenant:{} utilizador:{} sessao:{} estado:{}",
				identidade.getTenantId(), identidade.getIdUtilizador(), id, resultado.getEstado());
		return json(resultado, "getWahaEmparelhamento");
	}

	@PutMapping("/pedirWahaCodigo/{tenantId}/{idSessao}")
	@ResponseBody
	public String pedirWahaCodigo(@PathVariable String tenantId, @PathVariable String idSessao,
			HttpServletRequest request, HttpServletResponse response) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		int id = inteiro(idSessao, "Sessão inválida.");
		response.setHeader("Cache-Control", "no-store");
		WahaSessaoData resultado = wahaHelper.pedeCodigo(identidade.getTenantId(), id);
		log.info("WahaWS | pedirWahaCodigo | tenant:{} utilizador:{} sessao:{} estado:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), id, resultado.getEstado());
		return json(resultado, "pedirWahaCodigo");
	}

	@PutMapping("/acaoWahaSessao/{tenantId}/{idSessao}/{acao}")
	@ResponseBody
	public String acaoWahaSessao(@PathVariable String tenantId, @PathVariable String idSessao,
			@PathVariable String acao, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		int id = inteiro(idSessao, "Sessão inválida.");
		WahaSessaoData resultado = wahaHelper.acao(identidade, id, acao);
		log.info("WahaWS | acaoWahaSessao | tenant:{} utilizador:{} sessao:{} acao:{} estado:{}",
				identidade.getTenantId(), identidade.getIdUtilizador(), id, acao, resultado.getEstado());
		return json(resultado, "acaoWahaSessao");
	}

	@PutMapping("/enviarWahaTeste/{tenantId}")
	@ResponseBody
	public String enviarWahaTeste(@PathVariable String tenantId,
			@RequestBody(required = false) PedidoWahaTesteData parmPedido, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		WahaTesteData resultado = wahaHelper.enviaTeste(identidade, parmPedido);
		log.info("WahaWS | enviarWahaTeste | tenant:{} utilizador:{} sessao:{} estado:{} tamanho:{}",
				identidade.getTenantId(), identidade.getIdUtilizador(), parmPedido.getIdSessao(),
				resultado == null ? null : resultado.getEstado(), WahaFormato.tamanho(parmPedido.getTexto()));
		return json(resultado, "enviarWahaTeste");
	}

	@PutMapping("/getWahaTestes/{tenantId}")
	@ResponseBody
	public String getWahaTestes(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		log.info("WahaWS | getWahaTestes | tenant:{} utilizador:{}", identidade.getTenantId(),
				identidade.getIdUtilizador());
		return json(wahaHelper.listaTestes(identidade.getTenantId()), "getWahaTestes");
	}

	// ==================== notificacoes (whatsapp-waha-notificacoes T1-T5) ====================

	@PutMapping("/getWahaNotificacoes/{tenantId}")
	@ResponseBody
	public String getWahaNotificacoes(@PathVariable String tenantId, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		WahaNotificacoesData resultado = wahaNotificacaoHelper.notificacoes(identidade.getTenantId());
		log.info("WahaWS | getWahaNotificacoes | tenant:{} utilizador:{}", identidade.getTenantId(),
				identidade.getIdUtilizador());
		return json(resultado, "getWahaNotificacoes");
	}

	@PutMapping("/setWahaTipo/{tenantId}")
	@ResponseBody
	public String setWahaTipo(@PathVariable String tenantId, @RequestBody(required = false) PedidoWahaTipoData parmPedido,
			HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		WahaTipoData resultado = wahaNotificacaoHelper.gravaTipo(identidade, parmPedido);
		log.info("WahaWS | setWahaTipo | tenant:{} utilizador:{} tipo:{} canal:{} sessao:{} treinadores:{} admins:{} "
				+ "equipas:{} tamanhoModelo:{}", identidade.getTenantId(), identidade.getIdUtilizador(), resultado.getTipo(),
				resultado.getCanal(), resultado.getIdSessao(), resultado.getStaffTreinadores(), resultado.getStaffAdmins(),
				resultado.getEscaloesTreinadores() == null ? null : resultado.getEscaloesTreinadores().size(),
				WahaFormato.tamanho(resultado.getModelo()));
		return json(resultado, "setWahaTipo");
	}

	@PutMapping("/setWahaConfig/{tenantId}")
	@ResponseBody
	public String setWahaConfig(@PathVariable String tenantId, @RequestBody(required = false) WahaConfigData parmPedido,
			HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		WahaConfigData resultado = wahaNotificacaoHelper.gravaConfig(identidade, parmPedido);
		log.info("WahaWS | setWahaConfig | tenant:{} utilizador:{} silencio:{} reenvio:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), resultado.getSilencio(), resultado.getReenvioManual());
		return json(resultado, "setWahaConfig");
	}

	@PutMapping("/getWahaEnvios/{tenantId}/{tipo}")
	@ResponseBody
	public String getWahaEnvios(@PathVariable String tenantId, @PathVariable String tipo, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		java.util.List<WahaEnvioData> resultado = wahaNotificacaoHelper.listaEnvios(identidade.getTenantId(), tipo);
		log.info("WahaWS | getWahaEnvios | tenant:{} utilizador:{} tipo:{} linhas:{}", identidade.getTenantId(),
				identidade.getIdUtilizador(), tipo, resultado.size());
		return json(resultado, "getWahaEnvios");
	}

	@PutMapping("/reenviarWahaEnvios/{tenantId}")
	@ResponseBody
	public String reenviarWahaEnvios(@PathVariable String tenantId,
			@RequestBody(required = false) PedidoWahaReenvioData parmPedido, HttpServletRequest request) {
		Identidade identidade = exigeSuperUtilizador(request, tenantId);
		if (parmPedido == null) {
			throw new PedidoInvalidoException("Pedido sem dados.");
		}
		WahaReenvioData resultado = new WahaReenvioData();
		resultado.setReenviados(wahaNotificacaoHelper.reenvia(identidade, parmPedido));
		return json(resultado, "reenviarWahaEnvios");
	}

	/** WH (D7/D8): POST da WAHA; HMAC-SHA512 do corpo bruto antes de qualquer leitura. */
	@PostMapping("/wahaWebhook")
	public ResponseEntity<Void> wahaWebhook(@RequestBody(required = false) byte[] corpo,
			@RequestHeader(value = "X-Webhook-Hmac", required = false) String hmac) {
		if (!WahaFormato.hmacValido(corpo, props.getWebhookSecret(), hmac)) {
			long agora = System.currentTimeMillis();
			long anterior = ultimoAviso.get();
			if (agora - anterior >= 60_000L && ultimoAviso.compareAndSet(anterior, agora)) {
				log.warn("WahaWS | wahaWebhook | assinatura invalida");
			}
			return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
		}
		try {
			wahaHelper.recebeWebhook(corpo);
		} catch (Exception e) {
			// 200 na mesma, para a WAHA nao repetir em ciclo
			log.error("WahaWS | wahaWebhook | Erro: {}", e.getClass().getSimpleName());
		}
		return ResponseEntity.ok().build();
	}
}
