package sm.core.data;

import java.sql.Timestamp;

/** Passkey de uma conta, como sai para o cliente: sem credential id, chave publica nem contador. */
public class PasskeyData {

	private int id;
	private String nomeAparelho;
	private Timestamp dataCriacao;
	private Timestamp dataUltimoUso;

	public int getId() {
		return id;
	}

	public void setId(int id) {
		this.id = id;
	}

	public String getNomeAparelho() {
		return nomeAparelho;
	}

	public void setNomeAparelho(String nomeAparelho) {
		this.nomeAparelho = nomeAparelho;
	}

	public Timestamp getDataCriacao() {
		return dataCriacao;
	}

	public void setDataCriacao(Timestamp dataCriacao) {
		this.dataCriacao = dataCriacao;
	}

	public Timestamp getDataUltimoUso() {
		return dataUltimoUso;
	}

	public void setDataUltimoUso(Timestamp dataUltimoUso) {
		this.dataUltimoUso = dataUltimoUso;
	}
}
