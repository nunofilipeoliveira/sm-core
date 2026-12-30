package sm.core.data;

/**
 * Linha do registo de notificacoes pela WAHA (desenho whatsapp-waha-notificacoes §4.1, T4). Nunca o texto, o numero completo nem o id da mensagem.
 */
public class WahaEnvioData {

	private int id;
	private int idEvento;
	private String dataCriacao;
	private String tipo;
	private String evento;
	private String nome;
	private String contacto;
	private String numeroMascarado;
	private String sessao;
	private String estado;
	private String erro;
	private String dataEnvio;
	private String dataEnviado;
	private String dataEntregue;
	private String dataLido;
	private Integer tamanhoTexto;
	private int reenvios;
	private boolean reenviavel;

	public WahaEnvioData() {
	}

	public int getId() {
		return id;
	}

	public void setId(int id) {
		this.id = id;
	}

	public int getIdEvento() {
		return idEvento;
	}

	public void setIdEvento(int idEvento) {
		this.idEvento = idEvento;
	}

	public String getDataCriacao() {
		return dataCriacao;
	}

	public void setDataCriacao(String dataCriacao) {
		this.dataCriacao = dataCriacao;
	}

	public String getTipo() {
		return tipo;
	}

	public void setTipo(String tipo) {
		this.tipo = tipo;
	}

	public String getEvento() {
		return evento;
	}

	public void setEvento(String evento) {
		this.evento = evento;
	}

	public String getNome() {
		return nome;
	}

	public void setNome(String nome) {
		this.nome = nome;
	}

	public String getContacto() {
		return contacto;
	}

	public void setContacto(String contacto) {
		this.contacto = contacto;
	}

	public String getNumeroMascarado() {
		return numeroMascarado;
	}

	public void setNumeroMascarado(String numeroMascarado) {
		this.numeroMascarado = numeroMascarado;
	}

	public String getSessao() {
		return sessao;
	}

	public void setSessao(String sessao) {
		this.sessao = sessao;
	}

	public String getEstado() {
		return estado;
	}

	public void setEstado(String estado) {
		this.estado = estado;
	}

	public String getErro() {
		return erro;
	}

	public void setErro(String erro) {
		this.erro = erro;
	}

	public String getDataEnvio() {
		return dataEnvio;
	}

	public void setDataEnvio(String dataEnvio) {
		this.dataEnvio = dataEnvio;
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

	public Integer getTamanhoTexto() {
		return tamanhoTexto;
	}

	public void setTamanhoTexto(Integer tamanhoTexto) {
		this.tamanhoTexto = tamanhoTexto;
	}

	public int getReenvios() {
		return reenvios;
	}

	public void setReenvios(int reenvios) {
		this.reenvios = reenvios;
	}

	public boolean isReenviavel() {
		return reenviavel;
	}

	public void setReenviavel(boolean reenviavel) {
		this.reenviavel = reenviavel;
	}
}
