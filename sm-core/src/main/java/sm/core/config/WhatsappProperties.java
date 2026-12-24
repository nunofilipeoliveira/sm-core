package sm.core.config;

import java.util.HashMap;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuracao do envio por WhatsApp (desenho notificacoes-whatsapp B1), so na configuracao do servidor (variaveis
 * de ambiente WHATSAPP_*). O token e o Phone Number ID nunca vao para a BD, respostas ou logs: sem toString.
 */
@Component
@ConfigurationProperties(prefix = "whatsapp")
public class WhatsappProperties {

	private String token = "";
	private String phoneNumberId = "";
	private String apiUrl = "https://graph.facebook.com/v21.0";
	private String template = "microciclo_publicado";
	private String idioma = "pt_PT";
	private boolean botaoUrl = true;
	private Map<String, String> clube = new HashMap<>();

	/** Token, Phone Number ID (so digitos), template e idioma preenchidos. */
	public boolean configurado() {
		return naoVazio(token) && phoneNumberId != null && phoneNumberId.trim().matches("\\d+") && naoVazio(template)
				&& naoVazio(idioma) && naoVazio(apiUrl);
	}

	private static boolean naoVazio(String parmValor) {
		return parmValor != null && !parmValor.trim().isEmpty();
	}

	public String getToken() {
		return token;
	}

	public void setToken(String token) {
		this.token = token;
	}

	public String getPhoneNumberId() {
		return phoneNumberId;
	}

	public void setPhoneNumberId(String phoneNumberId) {
		this.phoneNumberId = phoneNumberId;
	}

	public String getApiUrl() {
		return apiUrl;
	}

	public void setApiUrl(String apiUrl) {
		this.apiUrl = apiUrl;
	}

	public String getTemplate() {
		return template;
	}

	public void setTemplate(String template) {
		this.template = template;
	}

	public String getIdioma() {
		return idioma;
	}

	public void setIdioma(String idioma) {
		this.idioma = idioma;
	}

	public boolean isBotaoUrl() {
		return botaoUrl;
	}

	public void setBotaoUrl(boolean botaoUrl) {
		this.botaoUrl = botaoUrl;
	}

	public Map<String, String> getClube() {
		return clube;
	}

	public void setClube(Map<String, String> clube) {
		this.clube = clube;
	}
}
