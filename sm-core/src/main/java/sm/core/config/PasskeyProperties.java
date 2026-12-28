package sm.core.config;

import java.util.ArrayList;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * Entrada com impressao digital (passkeys/WebAuthn, desenho login-impressao-digital D9). Configuracao global,
 * igual para todos os tenants (dominio comum, X1). Sem rp-id ou sem origens: desligado (rotas recusadas, login
 * por palavra-passe intacto).
 */
@Component
@ConfigurationProperties(prefix = "sm.core.passkey")
public class PasskeyProperties {

	/** Host do frontend (ex.: sm.com.pt), sem esquema nem porta. Vazio: desligado. */
	private String rpId = "";
	private String rpNome = "Sports Manager";
	/** Origens aceites (ex.: https://sm.com.pt). */
	private List<String> origens = new ArrayList<>();

	/** rp-id e pelo menos uma origem preenchidos. */
	public boolean configurado() {
		return rpId != null && !rpId.isBlank() && origens != null
				&& origens.stream().anyMatch(o -> o != null && !o.isBlank());
	}

	public String getRpId() {
		return rpId;
	}

	public void setRpId(String rpId) {
		this.rpId = rpId;
	}

	public String getRpNome() {
		return rpNome;
	}

	public void setRpNome(String rpNome) {
		this.rpNome = rpNome;
	}

	public List<String> getOrigens() {
		return origens;
	}

	public void setOrigens(List<String> origens) {
		this.origens = origens;
	}
}
