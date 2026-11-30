package sm.core.data;

/** presenca-fisico: estado de um jogador num fisico ligado ao treino da presenca. */
public class PresencaJogadorFisicoData {

	private int idFisico;
	private String estado;
	private String motivo;
	/** hora de inicio do fisico (so nas respostas) */
	private String hora;

	public PresencaJogadorFisicoData() {
	}

	public PresencaJogadorFisicoData(int idFisico, String estado, String motivo, String hora) {
		this.idFisico = idFisico;
		this.estado = estado;
		this.motivo = motivo;
		this.hora = hora;
	}

	public int getIdFisico() { return idFisico; }
	public void setIdFisico(int idFisico) { this.idFisico = idFisico; }
	public String getEstado() { return estado; }
	public void setEstado(String estado) { this.estado = estado; }
	public String getMotivo() { return motivo; }
	public void setMotivo(String motivo) { this.motivo = motivo; }
	public String getHora() { return hora; }
	public void setHora(String hora) { this.hora = hora; }
}
