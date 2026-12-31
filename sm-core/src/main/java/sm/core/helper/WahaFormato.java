package sm.core.helper;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Funcoes puras do WhatsApp pela WAHA (desenho whatsapp-waha B2): estado dos testes por ACK, id curto da mensagem,
 * numero ligado, HMAC do webhook e inicio do texto. Notificacoes (whatsapp-waha-notificacoes B1): catalogo dos 12
 * tipos, modelos, silencio e duplicados. So JDK; self-check no {@link #main}.
 */
public final class WahaFormato {

	public static final String A_ENVIAR = "A_ENVIAR";
	public static final String ENVIADO = "ENVIADO";
	public static final String ENTREGUE = "ENTREGUE";
	public static final String LIDO = "LIDO";
	public static final String FALHOU = "FALHOU";
	public static final String SEM_WHATSAPP = "SEM_WHATSAPP";

	// estados das notificacoes (waha_envio)
	public static final String EM_FILA = "EM_FILA";
	public static final String EM_ESPERA = "EM_ESPERA";
	public static final String EM_ENVIO = "EM_ENVIO";
	public static final String SEM_NUMERO = "SEM_NUMERO";
	public static final String NUMERO_INVALIDO = "NUMERO_INVALIDO";
	public static final String DUPLICADO = "DUPLICADO";
	public static final String INATIVO = "INATIVO";
	public static final String SEM_SESSAO = "SEM_SESSAO";
	public static final String SESSAO_NAO_LIGADA = "SESSAO_NAO_LIGADA";
	public static final String NAO_ENVIADA_REINICIO = "NAO_ENVIADA_REINICIO";
	/** D14: estados que o reenvio manual aceita (com o texto guardado). */
	public static final Set<String> REENVIAVEIS = Set.of(FALHOU, SESSAO_NAO_LIGADA, SEM_SESSAO, NAO_ENVIADA_REINICIO);

	public static final String ATLETAS = "ATLETAS";
	public static final String STAFF = "STAFF";
	public static final int MAX_MODELO = 1000;
	public static final int MAX_TEXTO_FINAL = 4096;

	/** D1/D26: tipo de mensagem do catalogo fixo (§4.2). */
	public record Tipo(String codigo, String rotulo, String publico, List<String> variaveis, String sugerido,
			Map<String, String> exemplos) {
	}

	private static final Map<String, String> EXEMPLOS = Map.ofEntries(Map.entry("nome", "Ana Silva"),
			Map.entry("atleta", "João Silva"), Map.entry("clube", "HC MAIA"),
			Map.entry("link", "https://sm.com.pt/hcmaia"), Map.entry("semana", "28/12 a 03/01"),
			Map.entry("treinos", "3 treinos"), Map.entry("equipa", "Sub-15"), Map.entry("data", "sáb 04/01"),
			Map.entry("hora", "18:30"), Map.entry("horas", "18:30–20:00"), Map.entry("local", "Pavilhão"),
			Map.entry("adversario", "CD Porto"), Map.entry("periodo", "04/01 a 10/01"),
			Map.entry("afetados", "2 treinos e 1 jogo das tuas equipas"));

	private static Tipo tipo(String parmCodigo, String parmRotulo, String parmPublico, String parmSugerido,
			String... parmProprias) {
		List<String> variaveis = new java.util.ArrayList<>(List.of("nome", "atleta", "clube", "link"));
		variaveis.addAll(List.of(parmProprias));
		Map<String, String> exemplos = new LinkedHashMap<>();
		for (String v : variaveis) {
			exemplos.put(v, EXEMPLOS.get(v));
		}
		if ("CONVOCATORIA_JOGO".equals(parmCodigo)) {
			exemplos.put("local", "casa");
		}
		return new Tipo(parmCodigo, parmRotulo, parmPublico, List.copyOf(variaveis), parmSugerido, Map.copyOf(exemplos));
	}

	/** Assinatura e link no fim: o WhatsApp mostra por baixo o cartao com o logo SM e o do clube (Open Graph). */
	private static final String ASSINATURA = "\n\n_{clube} · SM Sports Management_\n{link}";

	/** Os 12 tipos, pela ordem do ecra (§4.2). Modelos sugeridos com a formatacao do WhatsApp (*negrito*, _italico_). */
	public static final List<Tipo> TIPOS = List.of(
			tipo("MICRO_CICLO_PUBLICADO", "Micro ciclo publicado", ATLETAS,
					"📅 *Micro ciclo publicado*\n\nOlá {nome}! Já está disponível o plano da semana de *{semana}* ({treinos}).\n\n👉 Consulta os treinos e confirma a tua presença."
							+ ASSINATURA,
					"semana", "treinos"),
			tipo("MICRO_CICLO_CANCELADO", "Micro ciclo cancelado", ATLETAS,
					"⚠️ *Micro ciclo cancelado*\n\nOlá {nome}! O plano da semana de *{semana}* foi cancelado.\n\nFica atento(a) a novas indicações."
							+ ASSINATURA,
					"semana"),
			tipo("CONVOCATORIA_JOGO", "Convocatória para jogo", ATLETAS,
					"🏆 *Convocatória*\n\nOlá {nome}! *{atleta}* foi convocado(a) para o jogo da equipa {equipa}.\n\n🆚 {adversario}\n📅 {data} · 🕒 {hora}\n📍 {local}"
							+ ASSINATURA,
					"equipa", "data", "hora", "adversario", "local"),
			tipo("TREINO_CANCELADO", "Treino cancelado", ATLETAS,
					"❌ *Treino cancelado*\n\nOlá {nome}! O treino {equipa} de *{data}* às *{hora}* foi cancelado."
							+ ASSINATURA,
					"equipa", "data", "hora"),
			tipo("TREINO_NOVO_ATLETA", "Treino novo", ATLETAS,
					"🆕 *Novo treino*\n\nOlá {nome}! Foi marcado um treino {equipa}:\n\n📅 {data}\n🕒 {horas}\n📍 {local}\n\n👉 Confirma a tua presença."
							+ ASSINATURA,
					"equipa", "data", "horas", "local"),
			tipo("TREINO_MUDOU", "Treino alterado", ATLETAS,
					"🔄 *Treino alterado*\n\nOlá {nome}! O treino {equipa} de *{data}* mudou:\n\n🕒 {horas}\n📍 {local}"
							+ ASSINATURA,
					"equipa", "data", "horas", "local"),
			tipo("AUSENCIA_INDICADA", "Atleta avisou que falta", STAFF,
					"🙋 *Ausência indicada*\n\nOlá {nome}! *{atleta}* avisou que não vai ao treino {equipa}.\n\n📅 {data} · 🕒 {hora}"
							+ ASSINATURA,
					"equipa", "data", "hora"),
			tipo("AUSENCIA_ANULADA", "Atleta afinal vai", STAFF,
					"✅ *Afinal vai ao treino*\n\nOlá {nome}! *{atleta}* afinal vai ao treino {equipa}.\n\n📅 {data} · 🕒 {hora}"
							+ ASSINATURA,
					"equipa", "data", "hora"),
			tipo("AUSENCIA_CONFIRMADA", "Falta confirmada após alteração", STAFF,
					"📌 *Falta confirmada*\n\nOlá {nome}! Depois da alteração do treino {equipa}, *{atleta}* confirmou que não vai.\n\n📅 {data} · 🕒 {hora}"
							+ ASSINATURA,
					"equipa", "data", "hora"),
			tipo("INDISPONIBILIDADE_INDICADA", "Indisponibilidade indicada", STAFF,
					"🚫 *Indisponibilidade*\n\nOlá {nome}! *{atleta}* ({equipa}) está indisponível de *{periodo}*.\n\nAfeta: {afetados}."
							+ ASSINATURA,
					"equipa", "periodo", "afetados"),
			tipo("INDISPONIBILIDADE_ALTERADA", "Indisponibilidade alterada", STAFF,
					"🔄 *Indisponibilidade alterada*\n\nOlá {nome}! *{atleta}* ({equipa}) está agora indisponível de *{periodo}*.\n\nAfeta: {afetados}."
							+ ASSINATURA,
					"equipa", "periodo", "afetados"),
			tipo("INDISPONIBILIDADE_CANCELADA", "Indisponibilidade cancelada", STAFF,
					"✅ *Indisponibilidade cancelada*\n\nOlá {nome}! *{atleta}* ({equipa}) já não está indisponível de *{periodo}*."
							+ ASSINATURA,
					"equipa", "periodo"));

	private static final Pattern VARIAVEL = Pattern.compile("\\{([A-Za-z_]+)\\}");
	private static final DateTimeFormatter DDMM = DateTimeFormatter.ofPattern("dd/MM");
	private static final DateTimeFormatter YMD = DateTimeFormatter.BASIC_ISO_DATE;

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

	// ==================== notificacoes (whatsapp-waha-notificacoes B1) ====================

	/** Tipo do catalogo, ou null. */
	public static Tipo tipo(String parmCodigo) {
		for (Tipo t : TIPOS) {
			if (t.codigo().equals(parmCodigo)) {
				return t;
			}
		}
		return null;
	}

	/** D26: tipos para treinadores e ADMIN. */
	public static boolean staff(Tipo parmTipo) {
		return STAFF.equals(parmTipo.publico());
	}

	/** D22: primeira variavel {@code {xxx}} que o tipo nao tem (ex.: {@code "{motivo}"}), ou null. */
	public static String variavelInvalida(Tipo parmTipo, String parmModelo) {
		if (parmModelo == null) {
			return null;
		}
		Matcher m = VARIAVEL.matcher(parmModelo);
		while (m.find()) {
			if (!parmTipo.variaveis().contains(m.group(1))) {
				return m.group();
			}
		}
		return null;
	}

	/**
	 * Texto final: cada {@code {xxx}} com valor no mapa e trocada pelo valor limpo (sem quebras de linha); as outras
	 * chavetas ficam como texto. Cortado a 4096 code points.
	 */
	public static String aplica(String parmModelo, Map<String, String> parmValores) {
		if (parmModelo == null) {
			return "";
		}
		Matcher m = VARIAVEL.matcher(parmModelo);
		StringBuilder sb = new StringBuilder();
		while (m.find()) {
			String nome = m.group(1);
			m.appendReplacement(sb, Matcher.quoteReplacement(parmValores.containsKey(nome)
					? WhatsappFormato.limpaParametro(parmValores.get(nome))
					: m.group()));
		}
		m.appendTail(sb);
		String texto = sb.toString();
		if (tamanho(texto) > MAX_TEXTO_FINAL) {
			texto = texto.substring(0, texto.offsetByCodePoints(0, MAX_TEXTO_FINAL));
		}
		return texto;
	}

	/** D13: agora no silencio [inicio, fim[; atravessa a meia-noite quando inicio > fim; inicio = fim: nunca. */
	public static boolean emSilencio(LocalTime parmAgora, LocalTime parmInicio, LocalTime parmFim) {
		if (parmInicio.equals(parmFim)) {
			return false;
		}
		return parmInicio.isBefore(parmFim) ? !parmAgora.isBefore(parmInicio) && parmAgora.isBefore(parmFim)
				: !parmAgora.isBefore(parmInicio) || parmAgora.isBefore(parmFim);
	}

	/** {@code yyyymmdd} da segunda-feira -> {@code "28/12 a 03/01"}. */
	public static String semana(int parmSegunda) {
		LocalDate inicio = LocalDate.parse(String.valueOf(parmSegunda), YMD);
		return inicio.format(DDMM) + " a " + inicio.plusDays(6).format(DDMM);
	}

	/** D33: "1 treino e 0 jogos" (+ " das tuas equipas" para os treinadores), singular/plural como o sino. */
	public static String afetados(int parmTreinos, int parmJogos, boolean parmDasTuas) {
		return parmTreinos + (parmTreinos == 1 ? " treino" : " treinos") + " e " + parmJogos
				+ (parmJogos == 1 ? " jogo" : " jogos") + (parmDasTuas ? " das tuas equipas" : "");
	}

	/**
	 * D15, por evento: na mesma pessoa ({@code "J:"/"S:"/"U:" + id}) um numero repetido e sempre duplicado; entre
	 * pessoas diferentes so com o mesmo texto final.
	 */
	public static final class Duplicados {
		private final Set<String> porPessoa = new HashSet<>();
		private final Set<String> porTexto = new HashSet<>();

		/** true = envia; false = DUPLICADO. */
		public boolean novo(String parmPessoa, String parmNumero, String parmTexto) {
			boolean pessoaNova = porPessoa.add(parmPessoa + "|" + parmNumero);
			boolean textoNovo = porTexto.add(parmNumero + "|" + parmTexto);
			return pessoaNova && textoNovo;
		}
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
		// notificacoes (B1)
		confirma(TIPOS.size() == 12 && TIPOS.stream().map(Tipo::codigo).distinct().count() == 12, "12 tipos");
		for (Tipo t : TIPOS) {
			confirma(variavelInvalida(t, t.sugerido()) == null, "sugerido valido " + t.codigo());
			confirma(t.exemplos().keySet().containsAll(t.variaveis()), "exemplos " + t.codigo());
		}
		Tipo cancelado = tipo("TREINO_CANCELADO");
		confirma("{adversario}".equals(variavelInvalida(cancelado, "Olá {nome} {adversario}")), "CA4 adversario");
		confirma(variavelInvalida(cancelado, "Olá {nome} { x } {} {1} {{equipa}}") == null, "chavetas soltas");
		confirma("{motivo}".equals(variavelInvalida(tipo("AUSENCIA_INDICADA"), "{atleta} falta: {motivo}")),
				"motivo recusado");
		Tipo indCancelada = tipo("INDISPONIBILIDADE_CANCELADA");
		confirma(variavelInvalida(indCancelada, "{periodo}") == null, "periodo aceite");
		confirma("{afetados}".equals(variavelInvalida(indCancelada, "{periodo} {afetados}")), "afetados recusado");
		confirma(tipo("FALTA") == null && tipo(null) == null, "tipo desconhecido");
		confirma(staff(tipo("AUSENCIA_ANULADA")) && !staff(tipo("CONVOCATORIA_JOGO")), "staff");
		Map<String, String> valores = new LinkedHashMap<>();
		valores.put("nome", "Ana\nSilva");
		valores.put("local", "");
		confirma("Olá Ana Silva!  {x} {semana}".equals(aplica("Olá {nome}! {local} {x} {semana}", valores)), "aplica");
		confirma(tamanho(aplica("x".repeat(1000) + "{nome}", Map.of("nome", "y".repeat(5000)))) == 4096,
				"aplica corta");
		confirma("$1 \\".equals(aplica("{nome}", Map.of("nome", "$1 \\"))), "aplica literal");
		LocalTime h22 = LocalTime.of(22, 0);
		LocalTime h8 = LocalTime.of(8, 0);
		confirma(emSilencio(LocalTime.of(23, 0), h22, h8) && emSilencio(LocalTime.of(7, 59), h22, h8)
				&& emSilencio(h22, h22, h8), "silencio noite");
		confirma(!emSilencio(h8, h22, h8) && !emSilencio(LocalTime.of(12, 0), h22, h8), "fora do silencio");
		confirma(emSilencio(LocalTime.of(13, 0), LocalTime.of(12, 0), LocalTime.of(14, 0))
				&& !emSilencio(LocalTime.of(14, 0), LocalTime.of(12, 0), LocalTime.of(14, 0)), "silencio de dia");
		confirma(!emSilencio(h8, h8, h8), "inicio = fim");
		confirma("28/12 a 03/01".equals(semana(20261228)), "semana");
		confirma("1 treino e 0 jogos das tuas equipas".equals(afetados(1, 0, true)), "afetados treinador");
		confirma("3 treinos e 1 jogo".equals(afetados(3, 1, false)), "afetados admin");
		Duplicados d = new Duplicados();
		confirma(d.novo("J:1", "351912345678", "A"), "dup 1");
		confirma(!d.novo("J:1", "351912345678", "B"), "dup mesma ficha");
		confirma(!d.novo("J:2", "351912345678", "A"), "dup mesmo texto");
		confirma(d.novo("J:3", "351912345678", "C"), "dup texto diferente");
		Duplicados staff = new Duplicados();
		confirma(staff.novo("U:10", "351911111111", "Olá X") && !staff.novo("U:11", "351911111111", "Olá X"),
				"dois treinadores mesmo numero e texto");
		System.out.println("WahaFormato self-check OK");
	}

	private static void confirma(boolean parmCondicao, String parmCaso) {
		if (!parmCondicao) {
			throw new IllegalStateException("self-check falhou: " + parmCaso);
		}
	}
}
