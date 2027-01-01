package sm.core.data;

/**
 * Escalao que se pode escolher para os treinadores nos tipos de staff (desenho whatsapp-waha-equipas-treinadores B1).
 * ativo false = gravado mas sem equipa na epoca ativa.
 */
public class WahaEscalaoData {

	private Integer idEscalao;
	private String nome;
	private boolean ativo;

	public WahaEscalaoData() {
	}

	public Integer getIdEscalao() {
		return idEscalao;
	}

	public void setIdEscalao(Integer idEscalao) {
		this.idEscalao = idEscalao;
	}

	public String getNome() {
		return nome;
	}

	public void setNome(String nome) {
		this.nome = nome;
	}

	public boolean isAtivo() {
		return ativo;
	}

	public void setAtivo(boolean ativo) {
		this.ativo = ativo;
	}
}
