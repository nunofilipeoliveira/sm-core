package sm.core.helper;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;

/**
 * Funcoes puras do envio por WhatsApp (desenho notificacoes-whatsapp B2): normalizacao e mascara de numeros, semana
 * do micro ciclo e limpeza de parametros e de erros. So JDK; self-check no {@link #main}.
 */
public final class WhatsappFormato {

	private static final ZoneId LISBOA = ZoneId.of("Europe/Lisbon");
	private static final String[] PREFIXOS = { "+351", "00351", "351" };

	private WhatsappFormato() {
	}

	/** {@code "351"} + 9 digitos de um telemovel PT (R9, Q15), ou {@code null} se invalido. */
	public static String normaliza(String parmNumero) {
		if (parmNumero == null) {
			return null;
		}
		String n = parmNumero.replaceAll("[\\s\\u00A0\\u2007\\u202F\\-.()/]", "");
		for (String prefixo : PREFIXOS) {
			if (n.startsWith(prefixo) && n.length() - prefixo.length() == 9) {
				n = n.substring(prefixo.length());
				break;
			}
		}
		return n.matches("^9[0-9]{8}$") ? "351" + n : null;
	}

	/** Sem numero (distingue SEM_NUMERO de NUMERO_INVALIDO). */
	public static boolean vazio(String parmNumero) {
		return parmNumero == null || parmNumero.replace(' ', ' ').trim().isEmpty();
	}

	/** v3 (R4): {@code VAZIO}, {@code VALIDO} ou {@code INVALIDO}, segundo a R9. */
	public static String estado(String parmGuardado) {
		return vazio(parmGuardado) ? "VAZIO" : normaliza(parmGuardado) != null ? "VALIDO" : "INVALIDO";
	}

	/** v3 (Q23): valor a gravar na ficha: {@code ""} se vazio, os 9 digitos se valido, {@code null} se invalido. */
	public static String paraGravar(String parmEscrito) {
		if (vazio(parmEscrito)) {
			return "";
		}
		String numero = normaliza(parmEscrito);
		return numero == null ? null : numero.substring(3);
	}

	/** v3 (R17): o valor guardado ja corresponde ao valor a gravar (so se grava o que muda). */
	public static boolean igual(String parmGuardado, String parmGravar) {
		if (parmGravar == null || parmGravar.isEmpty()) {
			return vazio(parmGuardado);
		}
		return ("351" + parmGravar).equals(normaliza(parmGuardado));
	}

	/** {@code 9******78} a partir de um numero normalizado. */
	public static String mascara(String parmNormalizado) {
		if (parmNormalizado == null || parmNormalizado.length() < 9) {
			return null;
		}
		String nacional = parmNormalizado.substring(parmNormalizado.length() - 9);
		return nacional.charAt(0) + "******" + nacional.substring(7);
	}

	/** {@code yyyymmdd} da segunda-feira -> {@code "2026-12-28 a 2027-01-03"}. */
	public static String semana(int parmSegunda) {
		LocalDate inicio = LocalDate.parse(String.valueOf(parmSegunda), DateTimeFormatter.BASIC_ISO_DATE);
		return inicio.format(DateTimeFormatter.ISO_LOCAL_DATE) + " a "
				+ inicio.plusDays(6).format(DateTimeFormatter.ISO_LOCAL_DATE);
	}

	/** Segunda-feira da semana atual em Lisboa, {@code yyyymmdd} (teste, Q17). */
	public static int segundaAtual() {
		return Integer.parseInt(LocalDate.now(LISBOA).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
				.format(DateTimeFormatter.BASIC_ISO_DATE));
	}

	/** V2: parametros do template sem quebras de linha nem espacos repetidos. */
	public static String limpaParametro(String parmTexto) {
		if (parmTexto == null) {
			return "";
		}
		return parmTexto.replaceAll("[\\t\\r\\n]", " ").replaceAll(" {2,}", " ").trim();
	}

	/** V6: sem o Phone Number ID nem sequencias de 9 ou mais digitos, cortado a 255. */
	public static String saneiaErro(String parmTexto, String parmPhoneNumberId) {
		if (parmTexto == null) {
			return null;
		}
		String texto = parmTexto;
		if (parmPhoneNumberId != null && !parmPhoneNumberId.isEmpty()) {
			texto = texto.replace(parmPhoneNumberId, "***");
		}
		texto = texto.replaceAll("\\d{9,}", "***");
		return texto.length() > 255 ? texto.substring(0, 255) : texto;
	}

	/** Self-check, sem BD nem rede: {@code java -cp target/classes sm.core.helper.WhatsappFormato}. */
	public static void main(String[] args) {
		for (String ok : new String[] { "912345678", "912 345 678", "912-345-678", "+351912345678", "00351912345678",
				"351912345678", "(912) 345.678", "912 345 678" }) {
			confirma("351912345678".equals(normaliza(ok)), "valido: " + ok);
		}
		for (String ko : new String[] { "221234567", "91234567", "+34612345678", "abc", "351", "3519123456789",
				"", null, "９12345678" }) {
			confirma(normaliza(ko) == null, "invalido: " + ko);
		}
		confirma("351934567890".equals(normaliza("+351 934567890")), "CA3 T");
		confirma(vazio(""), "vazio ''");
		confirma(vazio(null), "vazio null");
		confirma(vazio("  "), "vazio espacos");
		confirma(!vazio("abc"), "nao vazio");
		confirma("9******78".equals(mascara("351912345678")), "mascara");
		confirma("2026-12-28 a 2027-01-03".equals(semana(20261228)), "semana com mudanca de ano");
		confirma("2025-02-24 a 2025-03-02".equals(semana(20250224)), "semana com fim de fevereiro");
		confirma(LocalDate.parse(String.valueOf(segundaAtual()), DateTimeFormatter.BASIC_ISO_DATE).getDayOfWeek()
				== DayOfWeek.MONDAY, "segunda atual");
		confirma("a b c".equals(limpaParametro(" a\n\tb   c ")), "limpaParametro");
		confirma("".equals(limpaParametro(null)), "limpaParametro null");
		String erro = saneiaErro("Object with ID '123456789012345' does not exist", "123456789012345");
		confirma(!erro.contains("123456789012345") && erro.contains("***"), "saneiaErro id");
		confirma(!saneiaErro("131030: recipient 351912345678 not allowed", "").contains("912345678"),
				"saneiaErro numero");
		confirma(saneiaErro("x".repeat(300), null).length() == 255, "saneiaErro corta");
		confirma(Objects.isNull(saneiaErro(null, "1")), "saneiaErro null");
		confirma("912000111".equals(paraGravar("+351 912 000 111")), "paraGravar CA18");
		confirma("".equals(paraGravar("  ")), "paraGravar espacos");
		confirma("".equals(paraGravar(null)), "paraGravar null");
		for (String ko : new String[] { "22123", "abc", "+34612345678" }) {
			confirma(paraGravar(ko) == null, "paraGravar invalido: " + ko);
		}
		confirma(igual("912 345 678", "912345678"), "igual com espacos");
		confirma(igual("912345678", "912345678"), "igual");
		confirma(igual(null, ""), "igual vazios");
		confirma(!igual("abc", ""), "igual abc vazio");
		confirma(!igual("", "912345678"), "igual vazio numero");
		confirma(igual("962222222", paraGravar("+351 962 222 222")), "igual paraGravar");
		confirma("INVALIDO".equals(estado("221234567")), "estado invalido");
		confirma("VAZIO".equals(estado("")), "estado vazio");
		confirma("VALIDO".equals(estado("+351 934567890")), "estado valido");
		System.out.println("WhatsappFormato self-check OK");
	}

	private static void confirma(boolean parmCondicao, String parmCaso) {
		if (!parmCondicao) {
			throw new IllegalStateException("self-check falhou: " + parmCaso);
		}
	}
}
