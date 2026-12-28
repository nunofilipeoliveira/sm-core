package sm.core.data;

import com.fasterxml.jackson.databind.JsonNode;

/** Corpo da verificacao (registo ou entrada): o desafio pendente e a credencial devolvida pelo browser. */
public class PasskeyVerificacaoData {

	private String idDesafio;
	private JsonNode credencial;

	public String getIdDesafio() {
		return idDesafio;
	}

	public void setIdDesafio(String idDesafio) {
		this.idDesafio = idDesafio;
	}

	public JsonNode getCredencial() {
		return credencial;
	}

	public void setCredencial(JsonNode credencial) {
		this.credencial = credencial;
	}
}
