package sm.core.data;

/**
 * Linha do registo de mensagens de teste pela WAHA (desenho whatsapp-waha §4.1). Sem o id da mensagem; destinatario so mascarado.
 */
public class WahaTesteData {

	private int id;
	private String dataEnvio;
	private String sessao;
	private String numeroMascarado;
	private String utilizador;
	private String estado;
	private String dataEnviado;
	private String dataEntregue;
	private String dataLido;
	private String erro;
	private int tamanhoTexto;
	private String inicioTexto;

	public WahaTesteData() {
	}

	public int getId() {
		return id;
	}

	public void setId(int id) {
		this.id = id;
	}

	public String getDataEnvio() {
		return dataEnvio;
	}

	public void setDataEnvio(String dataEnvio) {
		this.dataEnvio = dataEnvio;
	}

	public String getSessao() {
		return sessao;
	}

	public void setSessao(String sessao) {
		this.sessao = sessao;
	}

	public String getNumeroMascarado() {
		return numeroMascarado;
	}

	public void setNumeroMascarado(String numeroMascarado) {
		this.numeroMascarado = numeroMascarado;
	}

	public String getUtilizador() {
		return utilizador;
	}

	public void setUtilizador(String utilizador) {
		this.utilizador = utilizador;
	}

	public String getEstado() {
		return estado;
	}

	public void setEstado(String estado) {
		this.estado = estado;
	}

	public String getDataEnviado() {
		return dataEnviado;
	}

	public void setDataEnviado(String dataEnviado) {
		this.dataEnviado = dataEnviado;
	}

	public String getDataEntregue() {
		return dataEntregue;
	}

	public void setDataEntregue(String dataEntregue) {
		this.dataEntregue = dataEntregue;
	}

	public String getDataLido() {
		return dataLido;
	}

	public void setDataLido(String dataLido) {
		this.dataLido = dataLido;
	}

	public String getErro() {
		return erro;
	}

	public void setErro(String erro) {
		this.erro = erro;
	}

	public int getTamanhoTexto() {
		return tamanhoTexto;
	}

	public void setTamanhoTexto(int tamanhoTexto) {
		this.tamanhoTexto = tamanhoTexto;
	}

	public String getInicioTexto() {
		return inicioTexto;
	}

	public void setInicioTexto(String inicioTexto) {
		this.inicioTexto = inicioTexto;
	}
}
