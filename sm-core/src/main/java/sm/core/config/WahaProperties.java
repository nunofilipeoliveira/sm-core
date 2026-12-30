package sm.core.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Configuracao do servidor WAHA (desenho whatsapp-waha B1), so na configuracao do servidor (variaveis de ambiente
 * SM_CORE_WAHA_*). URL, chave API e segredo do webhook nunca vao para a BD, respostas ou logs: sem toString.
 */
@Component
@ConfigurationProperties(prefix = "sm.core.waha")
public class WahaProperties {

	private String url = "";
	private String apiKey = "";
	private String webhookUrl = "";
	private String webhookSecret = "";

	/** URL http(s) e chave API preenchidas. */
	public boolean configurado() {
		String u = url == null ? "" : url.trim();
		return naoVazio(apiKey) && (u.startsWith("http://") || u.startsWith("https://"));
	}

	/** URL e segredo do webhook preenchidos (confirmacao de rececao). */
	public boolean webhookConfigurado() {
		return naoVazio(webhookUrl) && naoVazio(webhookSecret);
	}

	private static boolean naoVazio(String parmValor) {
		return parmValor != null && !parmValor.trim().isEmpty();
	}

	public String getUrl() {
		return url;
	}

	public void setUrl(String url) {
		this.url = url;
	}

	public String getApiKey() {
		return apiKey;
	}

	public void setApiKey(String apiKey) {
		this.apiKey = apiKey;
	}

	public String getWebhookUrl() {
		return webhookUrl;
	}

	public void setWebhookUrl(String webhookUrl) {
		this.webhookUrl = webhookUrl;
	}

	public String getWebhookSecret() {
		return webhookSecret;
	}

	public void setWebhookSecret(String webhookSecret) {
		this.webhookSecret = webhookSecret;
	}
}
