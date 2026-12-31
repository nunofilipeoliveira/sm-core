package sm.core.helper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import sm.core.config.WahaProperties;
import sm.core.data.PedidoWahaTesteData;
import sm.core.data.WahaEstadoData;
import sm.core.data.WahaSessaoData;
import sm.core.data.WahaTesteData;
import sm.core.security.ConflitoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;

/**
 * WhatsApp pela WAHA (desenho whatsapp-waha B3): sessoes criadas pela SM, emparelhamento, gestao, mensagem de teste e
 * confirmacao de rececao por webhook. Logs so com tenant, utilizador, id da sessao, acao, estado e tamanho: nunca URL,
 * chave, segredo, QR, codigo, numeros completos, texto ou id da mensagem.
 */
@Component
public class WahaHelper {

	private static final Logger log = LoggerFactory.getLogger(WahaHelper.class);

	private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	// estado do servidor (W1)
	private static final String LIGADA = "LIGADA";
	private static final String NAO_CONFIGURADA = "NAO_CONFIGURADA";
	private static final String SEM_RESPOSTA = "SEM_RESPOSTA";
	private static final String CHAVE_RECUSADA = "CHAVE_RECUSADA";
	private static final String ERRO = "ERRO";

	// estados da sessao
	private static final String WORKING = "WORKING";
	private static final String SCAN_QR_CODE = "SCAN_QR_CODE";
	private static final String NAO_EXISTE = "NAO_EXISTE";

	private static final Set<String> ACOES = Set.of("PARAR", "INICIAR", "REINICIAR", "RECRIAR", "REMOVER");

	// D22
	private static final String MSG_NAO_CONFIGURADA = "WAHA não configurada no servidor.";
	private static final String MSG_SEM_RESPOSTA = "Sem resposta do servidor WAHA.";
	private static final String MSG_CHAVE = "Chave API recusada pelo servidor WAHA.";
	private static final String MSG_SEM_CODIGO = "O servidor WAHA não suporta código de emparelhamento: use o QR code.";
	private static final String MSG_NUMERO = "Número inválido: use um telemóvel português de 9 dígitos começado por 9.";
	private static final String MSG_SESSAO = "Sessão inválida.";

	/** Tabelas com ACK por webhook (constantes: nunca vem do pedido). */
	private static final String[] TABELAS_ACK = { "waha_teste", "waha_envio" };

	private static final int LIMITE_HORA = 10;
	private static final int MAX_TEXTO = 1000;

	private final DBUtils dbUtils;
	private final WahaProperties props;
	private final ObjectMapper mapper = new ObjectMapper();
	// HTTP/1.1: em http:// o cliente Java tenta o upgrade para HTTP/2 (h2c), que a WAHA (Node) nao aceita -> IOException
	private final HttpClient http = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(3)).build();
	private final SecureRandom random = new SecureRandom();

	private record Resposta(int status, JsonNode json) {
		boolean ok() {
			return status / 100 == 2;
		}
	}

	/** Registo ativo de waha_sessao (numero_indicado com 351). */
	private static final class Linha {
		int id;
		String nomeSessao;
		String numeroIndicado;
		String numeroLigado;
		String nomeLigado;
		String ultimoEstado;
		Timestamp dataEstado;
		String criadoPor;
		Timestamp dataCriacao;
	}

	public WahaHelper(DBUtils dbUtils, WahaProperties props) {
		this.dbUtils = dbUtils;
		this.props = props;
	}

	// ==================== cliente WAHA ====================

	/** Lanca ConflitoException D22 sem configuracao ou sem resposta; o resto decide quem chama. */
	private Resposta waha(String parmMetodo, String parmCaminho, JsonNode parmCorpo, int parmSegundos) {
		if (!props.configurado()) {
			throw new ConflitoException(MSG_NAO_CONFIGURADA);
		}
		try {
			String base = props.getUrl().trim().replaceAll("/+$", "");
			HttpRequest.Builder pedido = HttpRequest.newBuilder(URI.create(base + parmCaminho))
					.timeout(Duration.ofSeconds(parmSegundos)).header("X-Api-Key", props.getApiKey().trim())
					.header("Accept", "application/json");
			if (parmCorpo != null) {
				pedido.header("Content-Type", "application/json").method(parmMetodo,
						HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(parmCorpo)));
			} else {
				pedido.method(parmMetodo, HttpRequest.BodyPublishers.noBody());
			}
			HttpResponse<String> resposta = http.send(pedido.build(), HttpResponse.BodyHandlers.ofString());
			return new Resposta(resposta.statusCode(), leJson(resposta.body()));
		} catch (IOException e) {
			// inclui HttpTimeoutException; so o tipo do erro (ex.: ConnectException), sem URL nem chave
			log.warn("WahaHelper | {} {} | sem resposta ({}: {})", parmMetodo,
					parmCaminho.replaceAll("\\?.*$", ""), e.getClass().getSimpleName(), PasskeyHelper.motivo(e));
			throw new ConflitoException(MSG_SEM_RESPOSTA);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new ConflitoException(MSG_SEM_RESPOSTA);
		} catch (IllegalArgumentException e) {
			// URL mal formada na configuracao (nao se regista a URL)
			throw new ConflitoException(MSG_NAO_CONFIGURADA);
		}
	}

	private JsonNode leJson(String parmCorpo) {
		try {
			return parmCorpo == null || parmCorpo.isEmpty() ? null : mapper.readTree(parmCorpo);
		} catch (IOException e) {
			return null;
		}
	}

	/** D22: mensagem de uma resposta nao 2xx (saneada, sem numeros). */
	private static String mensagemErro(Resposta parmResposta) {
		if (parmResposta.status() == 401 || parmResposta.status() == 403) {
			return MSG_CHAVE;
		}
		String detalhe = texto(parmResposta.json(), "message");
		if (detalhe == null) {
			detalhe = texto(parmResposta.json(), "error");
		}
		return WhatsappFormato.saneiaErro("Erro do servidor WAHA (HTTP " + parmResposta.status() + ")"
				+ (detalhe == null ? "" : ": " + detalhe), null);
	}

	private static Resposta exige2xx(Resposta parmResposta) {
		if (!parmResposta.ok()) {
			throw new ConflitoException(mensagemErro(parmResposta));
		}
		return parmResposta;
	}

	private static String texto(JsonNode parmNo, String parmCampo) {
		if (parmNo == null) {
			return null;
		}
		JsonNode valor = parmNo.path(parmCampo);
		return valor.isValueNode() && !valor.isNull() && !valor.asText().isEmpty() ? valor.asText() : null;
	}

	/** D6: config inteira da sessao (todas as sessoes sao da SM). Nunca registada. */
	private ObjectNode config() {
		ObjectNode config = mapper.createObjectNode();
		if (props.webhookConfigurado()) {
			ObjectNode webhook = config.putArray("webhooks").addObject();
			webhook.put("url", props.getWebhookUrl().trim());
			webhook.putArray("events").add("message.ack").add("session.status");
			webhook.putObject("hmac").put("key", props.getWebhookSecret());
			webhook.putObject("retries").put("policy", "constant").put("delaySeconds", 2).put("attempts", 3);
		}
		config.putObject("webjs").put("tagsEventsOn", true);
		return config;
	}

	private ObjectNode pedidoCriacao(String parmNome) {
		ObjectNode corpo = mapper.createObjectNode();
		corpo.put("name", parmNome);
		corpo.put("start", true);
		corpo.set("config", config());
		return corpo;
	}

	/** Sessao na WAHA, ou null se nao existe (404). */
	private JsonNode leSessao(String parmNome) {
		Resposta r = waha("GET", "/api/sessions/" + parmNome, null, 5);
		if (r.status() == 404) {
			return null;
		}
		exige2xx(r);
		return r.json() == null ? mapper.createObjectNode() : r.json();
	}

	private static String estadoDe(JsonNode parmSessao) {
		if (parmSessao == null) {
			return NAO_EXISTE;
		}
		String estado = texto(parmSessao, "status");
		return estado == null ? null : corta(estado, 30);
	}

	// ==================== W1 ====================

	public WahaEstadoData estado(int parmTenant) {
		WahaEstadoData resultado = new WahaEstadoData();
		resultado.setConfirmacaoRececao(props.webhookConfigurado());
		Map<String, JsonNode> sessoes = null;
		if (!props.configurado()) {
			resultado.setServidor(NAO_CONFIGURADA);
		} else {
			try {
				Resposta versao = waha("GET", "/api/server/version", null, 5);
				if (versao.status() == 401 || versao.status() == 403) {
					resultado.setServidor(CHAVE_RECUSADA);
				} else {
					if (versao.ok()) {
						resultado.setVersao(texto(versao.json(), "version"));
						resultado.setMotor(texto(versao.json(), "engine"));
						resultado.setTier(texto(versao.json(), "tier"));
					}
					Resposta lista = waha("GET", "/api/sessions?all=true", null, 5);
					if (lista.ok()) {
						resultado.setServidor(LIGADA);
						sessoes = new HashMap<>();
						if (lista.json() != null && lista.json().isArray()) {
							for (JsonNode s : lista.json()) {
								String nome = texto(s, "name");
								if (nome != null) {
									sessoes.put(nome, s);
								}
							}
						}
					} else if (lista.status() == 401 || lista.status() == 403) {
						resultado.setServidor(CHAVE_RECUSADA);
					} else {
						resultado.setServidor(ERRO);
						resultado.setErro(mensagemErro(lista));
					}
				}
			} catch (ConflitoException e) {
				resultado.setServidor(MSG_NAO_CONFIGURADA.equals(e.getMessage()) ? NAO_CONFIGURADA : SEM_RESPOSTA);
			}
		}
		try (Connection conn = dbUtils.getConnection()) {
			for (Linha linha : carregaAtivas(conn, parmTenant, null)) {
				String estado = null;
				if (sessoes != null) {
					JsonNode sessao = sessoes.get(linha.nomeSessao);
					estado = estadoDe(sessao);
					atualizaRegisto(conn, linha, estado, sessao);
				}
				resultado.getSessoes().add(dados(linha, estado));
			}
		} catch (SQLException e) {
			throw erroBD("estado", e);
		}
		return resultado;
	}

	/** D24: guarda o estado visto (so se mudou) e, em WORKING, o numero e o nome ligados. */
	private void atualizaRegisto(Connection conn, Linha parmLinha, String parmEstado, JsonNode parmSessao)
			throws SQLException {
		if (parmEstado == null) {
			return;
		}
		if (!parmEstado.equals(parmLinha.ultimoEstado)) {
			try (PreparedStatement ps = conn.prepareStatement("update waha_sessao set ultimo_estado = ?, "
					+ "data_estado = now() where id = ? and (ultimo_estado is null or ultimo_estado <> ?)")) {
				ps.setString(1, parmEstado);
				ps.setInt(2, parmLinha.id);
				ps.setString(3, parmEstado);
				ps.executeUpdate();
			}
			parmLinha.ultimoEstado = parmEstado;
			parmLinha.dataEstado = new Timestamp(System.currentTimeMillis());
		}
		if (WORKING.equals(parmEstado) && parmSessao != null) {
			JsonNode me = parmSessao.path("me");
			String numero = WahaFormato.numeroDeMe(texto(me, "id"));
			String nome = corta(texto(me, "pushName"), 100);
			// coalesce: um "me" em falta numa leitura nao apaga o que ja se sabe
			try (PreparedStatement ps = conn.prepareStatement("update waha_sessao set numero_ligado = coalesce(?, "
					+ "numero_ligado), nome_ligado = coalesce(?, nome_ligado), data_ligacao = now() where id = ?")) {
				ps.setString(1, numero);
				ps.setString(2, nome);
				ps.setInt(3, parmLinha.id);
				ps.executeUpdate();
			}
			if (numero != null) {
				parmLinha.numeroLigado = numero;
			}
			if (nome != null) {
				parmLinha.nomeLigado = nome;
			}
		}
	}

	private void atualizaRegisto(Linha parmLinha, String parmEstado, JsonNode parmSessao) {
		try (Connection conn = dbUtils.getConnection()) {
			atualizaRegisto(conn, parmLinha, parmEstado, parmSessao);
		} catch (SQLException e) {
			throw erroBD("atualizaRegisto", e);
		}
	}

	// ==================== W2 ====================

	public WahaSessaoData adiciona(Identidade parmIdentidade, String parmNumero) {
		String numero = WhatsappFormato.vazio(parmNumero) ? null : WhatsappFormato.normaliza(parmNumero);
		if (numero == null) {
			throw new PedidoInvalidoException(MSG_NUMERO);
		}
		int tenant = parmIdentidade.getTenantId();
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("select 1 from waha_sessao where tenant_id = ? and "
						+ "estado = '1' and (numero_indicado = ? or numero_ligado = ?) limit 1")) {
			ps.setInt(1, tenant);
			ps.setString(2, numero);
			ps.setString(3, numero);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					throw new PedidoInvalidoException("Este número já tem uma sessão.");
				}
			}
		} catch (SQLException e) {
			throw erroBD("adiciona", e);
		}
		String nome = "sm" + tenant + "_" + String.format("%08x", random.nextInt());
		Resposta criada = exige2xx(waha("POST", "/api/sessions", pedidoCriacao(nome), 10));
		String ultimo = estadoDe(criada.json());
		if (ultimo == null) {
			ultimo = "STARTING";
		}
		int id;
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("insert into waha_sessao (tenant_id, nome_sessao, "
						+ "numero_indicado, ultimo_estado, data_estado, datacriacao, id_utilizador_criacao) "
						+ "values (?, ?, ?, ?, now(), now(), ?)", Statement.RETURN_GENERATED_KEYS)) {
			ps.setInt(1, tenant);
			ps.setString(2, nome);
			ps.setString(3, numero);
			ps.setString(4, ultimo);
			ps.setInt(5, parmIdentidade.getIdUtilizador());
			ps.executeUpdate();
			try (ResultSet rs = ps.getGeneratedKeys()) {
				rs.next();
				id = rs.getInt(1);
			}
		} catch (SQLException e) {
			try {
				waha("DELETE", "/api/sessions/" + nome, null, 10);
			} catch (RuntimeException ignorado) {
				// melhor esforco: a sessao pode ficar orfa na WAHA (ignorada pela SM)
			}
			throw erroBD("adiciona", e);
		}
		return dados(carregaAtiva(tenant, id), ultimo);
	}

	// ==================== W3 / W4 ====================

	public WahaSessaoData emparelhamento(int parmTenant, int parmIdSessao) {
		return releSessao(carregaAtiva(parmTenant, parmIdSessao), true);
	}

	/** Le a sessao na WAHA, atualiza o registo e, se pedido e em SCAN_QR_CODE, junta o QR (D25). */
	private WahaSessaoData releSessao(Linha parmLinha, boolean parmComQr) {
		JsonNode sessao = leSessao(parmLinha.nomeSessao);
		String estado = estadoDe(sessao);
		atualizaRegisto(parmLinha, estado, sessao);
		WahaSessaoData d = dados(parmLinha, estado);
		if (parmComQr && SCAN_QR_CODE.equals(estado)) {
			JsonNode qr = exige2xx(waha("GET", "/api/" + parmLinha.nomeSessao + "/auth/qr?format=image", null, 5))
					.json();
			String tipo = texto(qr, "mimetype");
			String conteudo = texto(qr, "data");
			if (("image/png".equals(tipo) || "image/jpeg".equals(tipo)) && base64(conteudo)) {
				d.setQr("data:" + tipo + ";base64," + conteudo);
			}
		}
		return d;
	}

	private static boolean base64(String parmValor) {
		if (parmValor == null) {
			return false;
		}
		try {
			Base64.getDecoder().decode(parmValor);
			return true;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}

	public WahaSessaoData pedeCodigo(int parmTenant, int parmIdSessao) {
		Linha linha = carregaAtiva(parmTenant, parmIdSessao);
		JsonNode sessao = leSessao(linha.nomeSessao);
		String estado = estadoDe(sessao);
		atualizaRegisto(linha, estado, sessao);
		if (!SCAN_QR_CODE.equals(estado)) {
			throw new ConflitoException("A sessão não está à espera de emparelhamento.");
		}
		ObjectNode corpo = mapper.createObjectNode();
		corpo.put("phoneNumber", linha.numeroIndicado);
		Resposta r = waha("POST", "/api/" + linha.nomeSessao + "/auth/request-code", corpo, 10);
		if (r.status() == 400 || r.status() == 404 || r.status() == 422 || r.status() == 501) {
			throw new ConflitoException(MSG_SEM_CODIGO);
		}
		String codigo = texto(exige2xx(r).json(), "code");
		if (codigo == null) {
			throw new ConflitoException(MSG_SEM_CODIGO);
		}
		WahaSessaoData d = dados(linha, estado);
		d.setCodigo(codigo);
		return d;
	}

	// ==================== W5 ====================

	public WahaSessaoData acao(Identidade parmIdentidade, int parmIdSessao, String parmAcao) {
		if (parmAcao == null || !ACOES.contains(parmAcao)) {
			throw new PedidoInvalidoException("Ação inválida.");
		}
		int tenant = parmIdentidade.getTenantId();
		Linha linha = carregaAtiva(tenant, parmIdSessao);
		String caminho = "/api/sessions/" + linha.nomeSessao;
		switch (parmAcao) {
		case "PARAR":
			exige2xx(waha("POST", caminho + "/stop", null, 10));
			break;
		case "INICIAR":
			exige2xx(waha("POST", caminho + "/start", null, 10));
			break;
		case "REINICIAR":
			// reaplica a config D6 (ex.: webhook-url mudou); corpo do PUT a confirmar no Swagger
			ObjectNode corpo = mapper.createObjectNode();
			corpo.set("config", config());
			exige2xx(waha("PUT", caminho, corpo, 10));
			exige2xx(waha("POST", caminho + "/restart", null, 10));
			break;
		case "RECRIAR":
			if (leSessao(linha.nomeSessao) != null) {
				throw new ConflitoException("Ação não disponível neste estado.");
			}
			exige2xx(waha("POST", "/api/sessions", pedidoCriacao(linha.nomeSessao), 10));
			break;
		default: // REMOVER (D4): 2xx ou 404 marca; o resto nao muda o registo
			Resposta r = waha("DELETE", caminho, null, 10);
			if (r.status() != 404) {
				exige2xx(r);
			}
			try (Connection conn = dbUtils.getConnection();
					PreparedStatement ps = conn.prepareStatement("update waha_sessao set estado = '0', data_remocao "
							+ "= now(), id_utilizador_remocao = ? where id = ? and tenant_id = ? and estado = '1'")) {
				ps.setInt(1, parmIdentidade.getIdUtilizador());
				ps.setInt(2, linha.id);
				ps.setInt(3, tenant);
				ps.executeUpdate();
			} catch (SQLException e) {
				throw erroBD("acao", e);
			}
			return dados(linha, null);
		}
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("update waha_sessao set data_alteracao = now(), "
						+ "id_utilizador_alteracao = ? where id = ? and tenant_id = ?")) {
			ps.setInt(1, parmIdentidade.getIdUtilizador());
			ps.setInt(2, linha.id);
			ps.setInt(3, tenant);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw erroBD("acao", e);
		}
		return releSessao(linha, false);
	}

	// ==================== W6 ====================

	public WahaTesteData enviaTeste(Identidade parmIdentidade, PedidoWahaTesteData parmPedido) {
		String numero = WhatsappFormato.vazio(parmPedido.getNumero()) ? null
				: WhatsappFormato.normaliza(parmPedido.getNumero());
		if (numero == null) {
			throw new PedidoInvalidoException(MSG_NUMERO);
		}
		String texto = parmPedido.getTexto();
		if (texto == null || texto.isBlank()) {
			throw new PedidoInvalidoException("Escreva o texto da mensagem.");
		}
		if (WahaFormato.tamanho(texto) > MAX_TEXTO) {
			throw new PedidoInvalidoException("O texto tem mais de 1000 caracteres.");
		}
		if (parmPedido.getIdSessao() == null) {
			throw new PedidoInvalidoException(MSG_SESSAO);
		}
		int tenant = parmIdentidade.getTenantId();
		Linha linha = carregaAtiva(tenant, parmPedido.getIdSessao());
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("select count(*) from waha_teste t inner join "
						+ "waha_sessao s on s.id = t.id_sessao where s.tenant_id = ? and t.data_envio >= now() - "
						+ "interval 1 hour")) {
			ps.setInt(1, tenant);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next() && rs.getInt(1) >= LIMITE_HORA) {
					throw new ConflitoException("Limite de 10 testes por hora atingido. Tente mais tarde.");
				}
			}
		} catch (SQLException e) {
			throw erroBD("enviaTeste", e);
		}
		if (!WORKING.equals(estadoDe(leSessao(linha.nomeSessao)))) {
			throw new ConflitoException("A sessão não está ligada.");
		}
		Envio envio = envia(linha.nomeSessao, numero, texto);
		String estado = envio.estado();
		String idMensagem = envio.idMensagem();
		String erro = envio.erro();
		boolean enviado = WahaFormato.ENVIADO.equals(estado) || WahaFormato.ENTREGUE.equals(estado)
				|| WahaFormato.LIDO.equals(estado);
		try (Connection conn = dbUtils.getConnection()) {
			int id;
			try (PreparedStatement ps = conn.prepareStatement("insert into waha_teste (id_sessao, numero_mascarado, "
					+ "tamanho_texto, inicio_texto, estado, id_mensagem, erro, id_utilizador, data_envio, data_enviado) "
					+ "values (?, ?, ?, ?, ?, ?, ?, ?, now(), if(? = 1, now(), null))",
					Statement.RETURN_GENERATED_KEYS)) {
				ps.setInt(1, linha.id);
				ps.setString(2, WhatsappFormato.mascara(numero));
				ps.setInt(3, WahaFormato.tamanho(texto));
				ps.setString(4, WahaFormato.inicioTexto(texto));
				ps.setString(5, estado);
				ps.setString(6, idMensagem);
				ps.setString(7, erro);
				ps.setInt(8, parmIdentidade.getIdUtilizador());
				ps.setInt(9, enviado ? 1 : 0);
				ps.executeUpdate();
				try (ResultSet rs = ps.getGeneratedKeys()) {
					rs.next();
					id = rs.getInt(1);
				}
			}
			List<WahaTesteData> lista = carregaTestes(conn, tenant, id);
			return lista.isEmpty() ? null : lista.get(0);
		} catch (SQLException e) {
			throw erroBD("enviaTeste", e);
		}
	}

	/** Resultado de um envio: estado (A_ENVIAR/ENVIADO/.../FALHOU/SEM_WHATSAPP), id curto e erro saneado. */
	record Envio(String estado, String idMensagem, String erro) {
	}

	/**
	 * check-exists (melhor esforco) + sendText, sincrono. Nunca lanca: sem configuracao ou sem resposta -> FALHOU com a
	 * mensagem D22 (whatsapp-waha-notificacoes B2, extraido de enviaTeste).
	 */
	Envio envia(String parmNomeSessao, String parmNumero, String parmTexto) {
		String estado = null;
		String idMensagem = null;
		String erro = null;
		String chatId = parmNumero + "@c.us";
		// D12: verificacao em melhor esforco; se falhar envia na mesma
		try {
			Resposta existe = waha("GET", "/api/contacts/check-exists?phone=" + parmNumero + "&session="
					+ parmNomeSessao, null, 5);
			if (existe.ok() && existe.json() != null) {
				if (existe.json().path("numberExists").isBoolean() && !existe.json().path("numberExists").asBoolean()) {
					estado = WahaFormato.SEM_WHATSAPP;
				} else if (texto(existe.json(), "chatId") != null) {
					chatId = texto(existe.json(), "chatId");
				}
			}
		} catch (ConflitoException e) {
			// sem verificacao
		}
		if (estado == null) {
			ObjectNode corpo = mapper.createObjectNode();
			corpo.put("session", parmNomeSessao);
			corpo.put("chatId", chatId);
			corpo.put("text", parmTexto);
			corpo.put("linkPreviewHighQuality", true);
			try {
				// cartao do link com o logo SM e o do clube: pronto (GOWS/NOWEB) ou gerado pela WAHA (WEBJS)
				Resposta enviada = enviaComCartao(corpo, parmTexto);
				if (enviada == null) {
					corpo.put("linkPreview", true);
					enviada = waha("POST", "/api/sendText", corpo, 10);
				}
				if (enviada.ok()) {
					idMensagem = idMensagem(enviada.json());
					JsonNode ack = enviada.json() == null ? null : enviada.json().path("ack");
					String inicial = ack != null && ack.isInt() ? WahaFormato.avanca(WahaFormato.A_ENVIAR, ack.asInt())
							: null;
					estado = inicial == null ? WahaFormato.A_ENVIAR : inicial;
				} else {
					estado = WahaFormato.FALHOU;
					erro = mensagemErro(enviada);
				}
			} catch (ConflitoException e) {
				estado = WahaFormato.FALHOU;
				erro = MSG_SEM_RESPOSTA.equals(e.getMessage())
						? MSG_SEM_RESPOSTA + " A mensagem pode ter sido enviada na mesma."
						: e.getMessage();
			}
		}
		return new Envio(estado, idMensagem, erro);
	}

	private static final Pattern LINK_CLUBE = Pattern.compile("https://sm\\.com\\.pt/([a-z0-9]+)/?");
	/** Ate quando nao se tenta o cartao pronto (o motor nao o suporta, ex.: WEBJS); volta a tentar ao fim de 1 h. */
	private volatile long semCartaoAte;

	/**
	 * Envia pelo /api/send/link-custom-preview com a imagem do clube (og-&lt;clube&gt;.png publicada com o frontend).
	 * Devolve null quando nao se aplica ou o motor o recusa: quem chama envia pelo sendText. Sem resposta lanca
	 * (a mensagem pode ter saido: nao se repete).
	 */
	private Resposta enviaComCartao(ObjectNode parmCorpo, String parmTexto) {
		Matcher link = LINK_CLUBE.matcher(parmTexto == null ? "" : parmTexto);
		if (!link.find() || System.currentTimeMillis() < semCartaoAte) {
			return null;
		}
		ObjectNode corpo = parmCorpo.deepCopy();
		ObjectNode preview = corpo.putObject("preview");
		preview.put("url", link.group());
		preview.put("title", "SM Sports Management");
		preview.put("description", "sm.com.pt/" + link.group(1));
		preview.putObject("image").put("url", "https://sm.com.pt/" + link.group(1) + "/og-" + link.group(1) + ".png");
		Resposta r = waha("POST", "/api/send/link-custom-preview", corpo, 15);
		if (r.ok()) {
			return r;
		}
		semCartaoAte = System.currentTimeMillis() + 3_600_000L;
		log.info("WahaHelper | enviaComCartao | cartao pronto recusado (HTTP {}): envio por sendText durante 1 h", r.status());
		return null;
	}

	/** Estado da sessao na WAHA (NAO_EXISTE se 404), ou null sem configuracao/resposta ou com erro. Nunca lanca. */
	String estadoSessao(String parmNomeSessao) {
		try {
			return estadoDe(leSessao(parmNomeSessao));
		} catch (ConflitoException e) {
			return null;
		}
	}

	/** D9: id da resposta do sendText (formato a confirmar), so o segmento final. */
	private static String idMensagem(JsonNode parmJson) {
		if (parmJson == null) {
			return null;
		}
		JsonNode id = parmJson.path("id");
		String valor = id.isTextual() ? id.asText() : texto(id, "_serialized");
		if (valor == null) {
			valor = texto(id, "id");
		}
		if (valor == null) {
			valor = texto(parmJson.path("key"), "id");
		}
		return WahaFormato.idCurto(valor);
	}

	// ==================== W7 ====================

	public List<WahaTesteData> listaTestes(int parmTenant) {
		try (Connection conn = dbUtils.getConnection()) {
			return carregaTestes(conn, parmTenant, null);
		} catch (SQLException e) {
			throw erroBD("listaTestes", e);
		}
	}

	/** Ultimos 50 do tenant, ou so o teste parmId. Nunca le o id_mensagem. */
	private List<WahaTesteData> carregaTestes(Connection conn, int parmTenant, Integer parmId) throws SQLException {
		List<WahaTesteData> lista = new ArrayList<>();
		try (PreparedStatement ps = conn.prepareStatement("select t.id, t.numero_mascarado, t.tamanho_texto, "
				+ "t.inicio_texto, t.estado, t.erro, t.data_envio, t.data_enviado, t.data_entregue, t.data_lido, "
				+ "s.numero_ligado, s.numero_indicado, u.nome from waha_teste t inner join waha_sessao s on s.id = "
				+ "t.id_sessao left join utilizadores u on u.id = t.id_utilizador where s.tenant_id = ?"
				+ (parmId == null ? "" : " and t.id = ?") + " order by t.data_envio desc, t.id desc limit 50")) {
			ps.setInt(1, parmTenant);
			if (parmId != null) {
				ps.setInt(2, parmId);
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					WahaTesteData d = new WahaTesteData();
					d.setId(rs.getInt("id"));
					d.setDataEnvio(formata(rs.getTimestamp("data_envio")));
					d.setSessao(nacional(rs.getString("numero_ligado") != null ? rs.getString("numero_ligado")
							: rs.getString("numero_indicado")));
					d.setNumeroMascarado(rs.getString("numero_mascarado"));
					d.setUtilizador(rs.getString("nome"));
					d.setEstado(rs.getString("estado"));
					d.setDataEnviado(formata(rs.getTimestamp("data_enviado")));
					d.setDataEntregue(formata(rs.getTimestamp("data_entregue")));
					d.setDataLido(formata(rs.getTimestamp("data_lido")));
					d.setErro(rs.getString("erro"));
					d.setTamanhoTexto(rs.getInt("tamanho_texto"));
					d.setInicioTexto(rs.getString("inicio_texto"));
					lista.add(d);
				}
			}
		}
		return lista;
	}

	// ==================== webhook ====================

	/** WH, ja com HMAC valido. O tenant vem so do registo da sessao; sem chamadas a WAHA. */
	public void recebeWebhook(byte[] parmCorpo) throws SQLException {
		JsonNode raiz;
		try {
			raiz = mapper.readTree(parmCorpo);
		} catch (IOException e) {
			return;
		}
		if (raiz == null) {
			return;
		}
		String evento = texto(raiz, "event");
		String nomeSessao = texto(raiz, "session");
		JsonNode payload = raiz.path("payload");
		if (nomeSessao == null || !("message.ack".equals(evento) || "session.status".equals(evento))) {
			return;
		}
		try (Connection conn = dbUtils.getConnection()) {
			Integer idSessao = null;
			try (PreparedStatement ps = conn.prepareStatement(
					"select id from waha_sessao where nome_sessao_ativa = ?")) {
				ps.setString(1, nomeSessao);
				try (ResultSet rs = ps.executeQuery()) {
					if (rs.next()) {
						idSessao = rs.getInt(1);
					}
				}
			}
			if (idSessao == null) {
				return;
			}
			if ("session.status".equals(evento)) {
				String status = corta(texto(payload, "status"), 30);
				if (status != null) {
					try (PreparedStatement ps = conn.prepareStatement("update waha_sessao set ultimo_estado = ?, "
							+ "data_estado = now() where id = ? and (ultimo_estado is null or ultimo_estado <> ?)")) {
						ps.setString(1, status);
						ps.setInt(2, idSessao);
						ps.setString(3, status);
						ps.executeUpdate();
					}
				}
				return;
			}
			if (!payload.path("fromMe").asBoolean(true) || !payload.path("ack").isInt()) {
				return;
			}
			int ack = payload.path("ack").asInt();
			JsonNode id = payload.path("id");
			String idCurto = WahaFormato.idCurto(id.isTextual() ? id.asText() : texto(id, "_serialized"));
			if (idCurto == null) {
				return;
			}
			// B2: o mesmo tratamento para os testes e para as notificacoes (nomes de tabela constantes)
			for (String tabela : TABELAS_ACK) {
				Map<Integer, String> linhas = new HashMap<>();
				try (PreparedStatement ps = conn.prepareStatement(
						"select id, estado from " + tabela + " where id_sessao = ? and id_mensagem = ?")) {
					ps.setInt(1, idSessao);
					ps.setString(2, idCurto);
					try (ResultSet rs = ps.executeQuery()) {
						while (rs.next()) {
							linhas.put(rs.getInt("id"), rs.getString("estado"));
						}
					}
				}
				for (Map.Entry<Integer, String> linha : linhas.entrySet()) {
					String novo = WahaFormato.avanca(linha.getValue(), ack);
					if (novo == null) {
						continue;
					}
					// "and estado = ?": repeticoes e concorrencia nao mudam nada
					try (PreparedStatement ps = conn.prepareStatement("update " + tabela + " set estado = ?, "
							+ "data_enviado = coalesce(data_enviado, if(? >= 1, now(), null)), data_entregue = "
							+ "coalesce(data_entregue, if(? = 2, now(), null)), data_lido = coalesce(data_lido, "
							+ "if(? >= 3, now(), null)) where id = ? and estado = ?")) {
						ps.setString(1, novo);
						ps.setInt(2, ack);
						ps.setInt(3, ack);
						ps.setInt(4, ack);
						ps.setInt(5, linha.getKey());
						ps.setString(6, linha.getValue());
						ps.executeUpdate();
					}
				}
			}
		}
	}

	// ==================== BD ====================

	/** Sessao ativa do tenant; inexistente, removida ou de outro tenant: 400 com a mesma mensagem. */
	private Linha carregaAtiva(int parmTenant, int parmId) {
		try (Connection conn = dbUtils.getConnection()) {
			List<Linha> linhas = carregaAtivas(conn, parmTenant, parmId);
			if (linhas.isEmpty()) {
				throw new PedidoInvalidoException(MSG_SESSAO);
			}
			return linhas.get(0);
		} catch (SQLException e) {
			throw erroBD("carregaAtiva", e);
		}
	}

	private List<Linha> carregaAtivas(Connection conn, int parmTenant, Integer parmId) throws SQLException {
		List<Linha> linhas = new ArrayList<>();
		try (PreparedStatement ps = conn.prepareStatement("select s.id, s.nome_sessao, s.numero_indicado, "
				+ "s.numero_ligado, s.nome_ligado, s.ultimo_estado, s.data_estado, s.datacriacao, u.nome "
				+ "from waha_sessao s left join utilizadores u on u.id = s.id_utilizador_criacao "
				+ "where s.tenant_id = ? and s.estado = '1'" + (parmId == null ? "" : " and s.id = ?")
				+ " order by s.datacriacao desc, s.id desc")) {
			ps.setInt(1, parmTenant);
			if (parmId != null) {
				ps.setInt(2, parmId);
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					Linha l = new Linha();
					l.id = rs.getInt("id");
					l.nomeSessao = rs.getString("nome_sessao");
					l.numeroIndicado = rs.getString("numero_indicado");
					l.numeroLigado = rs.getString("numero_ligado");
					l.nomeLigado = rs.getString("nome_ligado");
					l.ultimoEstado = rs.getString("ultimo_estado");
					l.dataEstado = rs.getTimestamp("data_estado");
					l.dataCriacao = rs.getTimestamp("datacriacao");
					l.criadoPor = rs.getString("nome");
					linhas.add(l);
				}
			}
		}
		return linhas;
	}

	/** D17/D18: numero completo (9 digitos) ao super-utilizador; aviso se o ligado e diferente do indicado. */
	private static WahaSessaoData dados(Linha parmLinha, String parmEstado) {
		WahaSessaoData d = new WahaSessaoData();
		d.setId(parmLinha.id);
		d.setNomeSessao(parmLinha.nomeSessao);
		d.setNumeroIndicado(nacional(parmLinha.numeroIndicado));
		d.setNumero(nacional(parmLinha.numeroLigado != null ? parmLinha.numeroLigado : parmLinha.numeroIndicado));
		d.setNomeLigado(parmLinha.nomeLigado);
		d.setAvisoNumero(parmLinha.numeroLigado != null && !parmLinha.numeroLigado.equals(parmLinha.numeroIndicado));
		d.setEstado(parmEstado);
		d.setUltimoEstado(parmLinha.ultimoEstado);
		d.setDataEstado(formata(parmLinha.dataEstado));
		d.setCriadoPor(parmLinha.criadoPor);
		d.setDataCriacao(formata(parmLinha.dataCriacao));
		return d;
	}

	/** {@code 351912345678} -> {@code 912345678}; outros numeros tal como estao. */
	static String nacional(String parmNumero) {
		return parmNumero != null && parmNumero.length() == 12 && parmNumero.startsWith("351")
				? parmNumero.substring(3)
				: parmNumero;
	}

	private static String corta(String parmValor, int parmMax) {
		return parmValor != null && parmValor.length() > parmMax ? parmValor.substring(0, parmMax) : parmValor;
	}

	private static String formata(Timestamp parmData) {
		return parmData == null ? null : parmData.toLocalDateTime().format(DATA_HORA);
	}

	private static IllegalStateException erroBD(String parmMetodo, SQLException e) {
		log.error("WahaHelper | " + parmMetodo + " | Erro: " + e.getMessage(), e);
		return new IllegalStateException("Erro de base de dados.", e);
	}
}
