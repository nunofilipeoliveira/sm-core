package sm.core.helper;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Funcoes puras do WhatsApp pela WAHA (desenho whatsapp-waha B2): estado dos testes por ACK, id curto da mensagem,
 * numero ligado, HMAC do webhook e inicio do texto. So JDK; self-check no {@link #main}.
 */
public final class WahaFormato {

	public static final String A_ENVIAR = "A_ENVIAR";
	public static final String ENVIADO = "ENVIADO";
	public static final String ENTREGUE = "ENTREGUE";
	public static final String LIDO = "LIDO";
	public static final String FALHOU = "FALHOU";
	public static final String SEM_WHATSAPP = "SEM_WHATSAPP";

	/** Ordem dos estados que avancam (indice = ordem). */
	private static final List<String> ORDEM = List.of(A_ENVIAR, ENVIADO, ENTREGUE, LIDO);
	private static final Pattern ME_ID = Pattern.compile("^(\\d{1,20})@c\\.us$");

	private WahaFormato() {
	}

	/** D9: segmento depois do ultimo {@code _} (sem o numero), cortado a 128; null se vazio. */
	public static String idCurto(String parmId) {
		if (parmId == null) {
			return null;
		}
		String id = parmId.substring(parmId.lastIndexOf('_') + 1).trim();
		if (id.isEmpty()) {
			return null;
		}
		return id.length() > 128 ? id.substring(0, 128) : id;
	}

	/** ACK da WAHA -> estado do teste, ou null se desconhecido. */
	public static String estadoAck(int parmAck) {
		switch (parmAck) {
		case -1:
			return FALHOU;
		case 0:
			return A_ENVIAR;
		case 1:
			return ENVIADO;
		case 2:
			return ENTREGUE;
		case 3:
		case 4:
			return LIDO;
		default:
			return null;
		}
	}

	/**
	 * D10: novo estado depois de um ACK, ou null (sem mudanca). So avanca para ordem maior; ERROR so depois de
	 * A_ENVIAR; FALHOU por ACK ainda pode passar a ENTREGUE/LIDO; SEM_WHATSAPP nunca muda.
	 */
	public static String avanca(String parmAtual, int parmAck) {
		String novo = estadoAck(parmAck);
		if (novo == null || parmAtual == null || SEM_WHATSAPP.equals(parmAtual)) {
			return null;
		}
		if (FALHOU.equals(novo)) {
			return A_ENVIAR.equals(parmAtual) ? FALHOU : null;
		}
		if (FALHOU.equals(parmAtual)) {
			return ORDEM.indexOf(novo) >= 2 ? novo : null;
		}
		int atual = ORDEM.indexOf(parmAtual);
		return atual >= 0 && ORDEM.indexOf(novo) > atual ? novo : null;
	}

	/** Digitos de {@code me.id} quando termina em {@code @c.us} (ate 20), senao null. */
	public static String numeroDeMe(String parmMeId) {
		if (parmMeId == null) {
			return null;
		}
		Matcher m = ME_ID.matcher(parmMeId.trim());
		return m.matches() ? m.group(1) : null;
	}

	/** HMAC-SHA512 do corpo bruto em hex, comparado em tempo constante; segredo/corpo/cabecalho em falta: false. */
	public static boolean hmacValido(byte[] parmCorpo, String parmSegredo, String parmHexRecebido) {
		if (parmCorpo == null || parmSegredo == null || parmSegredo.isEmpty() || parmHexRecebido == null
				|| parmHexRecebido.isBlank()) {
			return false;
		}
		String esperado = hmacHex(parmCorpo, parmSegredo);
		return esperado != null && MessageDigest.isEqual(esperado.getBytes(StandardCharsets.US_ASCII),
				parmHexRecebido.trim().toLowerCase(Locale.ROOT).getBytes(StandardCharsets.US_ASCII));
	}

	static String hmacHex(byte[] parmCorpo, String parmSegredo) {
		try {
			Mac mac = Mac.getInstance("HmacSHA512");
			mac.init(new SecretKeySpec(parmSegredo.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
			return HexFormat.of().formatHex(mac.doFinal(parmCorpo));
		} catch (GeneralSecurityException e) {
			return null;
		}
	}

	/**
	 * D13: primeiros 30 code points, sem quebras de linha, com sequencias de 9+ digitos trocadas por {@code ***}
	 * (trocadas antes de cortar, para nao ficar meio numero no fim).
	 */
	public static String inicioTexto(String parmTexto) {
		if (parmTexto == null) {
			return null;
		}
		String texto = parmTexto.replaceAll("[\\t\\r\\n]", " ").replaceAll("(?:\\d[\\s.\\-]?){8,}\\d", "***");
		if (texto.codePointCount(0, texto.length()) > 30) {
			texto = texto.substring(0, texto.offsetByCodePoints(0, 30));
		}
		return texto;
	}

	/** Tamanho em code points. */
	public static int tamanho(String parmTexto) {
		return parmTexto == null ? 0 : parmTexto.codePointCount(0, parmTexto.length());
	}

	/** Self-check, sem BD nem rede: {@code java -cp target/classes sm.core.helper.WahaFormato}. */
	public static void main(String[] args) {
		confirma(ENVIADO.equals(avanca(A_ENVIAR, 1)), "avanca 0->1");
		confirma(ENTREGUE.equals(avanca(ENVIADO, 2)), "avanca 1->2");
		confirma(avanca(ENTREGUE, 2) == null, "repeticao");
		confirma(avanca(ENTREGUE, 1) == null, "nao recua");
		confirma(LIDO.equals(avanca(ENVIADO, 3)), "READ antes de DEVICE");
		confirma(avanca(LIDO, 2) == null, "DEVICE depois de READ");
		confirma(avanca(LIDO, 4) == null, "PLAYED depois de READ");
		confirma(FALHOU.equals(avanca(A_ENVIAR, -1)), "ERROR apos PENDING");
		confirma(avanca(ENVIADO, -1) == null, "ERROR apos ENVIADO ignorado");
		confirma(ENTREGUE.equals(avanca(FALHOU, 2)), "DEVICE apos FALHOU");
		confirma(LIDO.equals(avanca(FALHOU, 3)), "READ apos FALHOU");
		confirma(avanca(FALHOU, 1) == null, "SERVER apos FALHOU");
		for (int ack = -1; ack <= 4; ack++) {
			confirma(avanca(SEM_WHATSAPP, ack) == null, "SEM_WHATSAPP fixo " + ack);
		}
		confirma(avanca(A_ENVIAR, 7) == null, "ack desconhecido");
		confirma("3EB0AB".equals(idCurto("true_351912345678@c.us_3EB0AB")), "idCurto");
		confirma("3EB0AB".equals(idCurto("3EB0AB")), "idCurto sem _");
		confirma(idCurto("x_") == null && idCurto(null) == null && idCurto("") == null, "idCurto vazio");
		confirma(idCurto("a".repeat(200)).length() == 128, "idCurto corta");
		confirma("351912345678".equals(numeroDeMe("351912345678@c.us")), "numeroDeMe");
		confirma(numeroDeMe("123@lid") == null && numeroDeMe(null) == null, "numeroDeMe outro");
		byte[] corpo = "{\"event\":\"message.ack\"}".getBytes(StandardCharsets.UTF_8);
		String assinatura = hmacHex(corpo, "segredo-de-teste");
		confirma(assinatura != null && assinatura.length() == 128, "hmac sha512 hex");
		confirma(hmacValido(corpo, "segredo-de-teste", assinatura), "hmac valido");
		confirma(hmacValido(corpo, "segredo-de-teste", assinatura.toUpperCase(Locale.ROOT)), "hmac maiusculas");
		confirma(!hmacValido("{\"event\":\"message.ack \"}".getBytes(StandardCharsets.UTF_8), "segredo-de-teste",
				assinatura), "hmac corpo alterado");
		confirma(!hmacValido(corpo, "", assinatura), "hmac segredo vazio");
		confirma(!hmacValido(corpo, "segredo-de-teste", null), "hmac sem cabecalho");
		confirma(!hmacValido(null, "segredo-de-teste", assinatura), "hmac sem corpo");
		confirma(!hmacValido(corpo, "segredo-de-teste", "00"), "hmac curto");
		confirma("Olá teste".equals(inicioTexto("Olá\nteste")), "inicioTexto quebra");
		confirma(tamanho("Olá\nteste") == 9, "tamanho");
		String emojis = "😀".repeat(40);
		confirma(tamanho(inicioTexto(emojis)) == 30 && inicioTexto(emojis).equals("😀".repeat(30)),
				"inicioTexto emoji");
		confirma(tamanho("😀") == 1, "tamanho emoji");
		confirma("Ligue *** hoje".equals(inicioTexto("Ligue 912345678 hoje")), "inicioTexto 9 digitos");
		confirma("Ligue *** hoje".equals(inicioTexto("Ligue 912 345 678 hoje")), "inicioTexto numero com espacos");
		confirma("Treino 12.30 dia 5".equals(inicioTexto("Treino 12.30 dia 5")), "inicioTexto horas intactas");
		confirma(!inicioTexto("x".repeat(25) + " 912345678").contains("9123"), "inicioTexto numero no corte");
		System.out.println("WahaFormato self-check OK");
	}

	private static void confirma(boolean parmCondicao, String parmCaso) {
		if (!parmCondicao) {
			throw new IllegalStateException("self-check falhou: " + parmCaso);
		}
	}
}
