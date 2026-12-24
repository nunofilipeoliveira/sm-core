package sm.core.data;

/**
 * Linha do registo de envios do WhatsApp (desenho notificacoes-whatsapp §4.1). Sem o wamid: pode conter o numero
 * completo do destinatario (fica so na BD).
 */
public class WhatsappEnvioData {

	private int id;
	private String dataEnvio;
	private String origem;
	private Integer idMicroCiclo;
	private String semana;
	private String tipoPessoa;
	private Integer idPessoa;
	private String nome;
	private String tipoEntrada;
	private String nomeEntrada;
	private String numeroMascarado;
	private String estado;
	private String erro;
	private String utilizador;
	/** v3: ATLETA / PAI / MAE / STAFF; null no teste. */
	private String contacto;

	public WhatsappEnvioData() {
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

	public String getOrigem() {
		return origem;
	}

	public void setOrigem(String origem) {
		this.origem = origem;
	}

	public Integer getIdMicroCiclo() {
		return idMicroCiclo;
	}

	public void setIdMicroCiclo(Integer idMicroCiclo) {
		this.idMicroCiclo = idMicroCiclo;
	}

	public String getSemana() {
		return semana;
	}

	public void setSemana(String semana) {
		this.semana = semana;
	}

	public String getTipoPessoa() {
		return tipoPessoa;
	}

	public void setTipoPessoa(String tipoPessoa) {
		this.tipoPessoa = tipoPessoa;
	}

	public Integer getIdPessoa() {
		return idPessoa;
	}

	public void setIdPessoa(Integer idPessoa) {
		this.idPessoa = idPessoa;
	}

	public String getNome() {
		return nome;
	}

	public void setNome(String nome) {
		this.nome = nome;
	}

	public String getTipoEntrada() {
		return tipoEntrada;
	}

	public void setTipoEntrada(String tipoEntrada) {
		this.tipoEntrada = tipoEntrada;
	}

	public String getNomeEntrada() {
		return nomeEntrada;
	}

	public void setNomeEntrada(String nomeEntrada) {
		this.nomeEntrada = nomeEntrada;
	}

	public String getNumeroMascarado() {
		return numeroMascarado;
	}

	public void setNumeroMascarado(String numeroMascarado) {
		this.numeroMascarado = numeroMascarado;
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

	public String getUtilizador() {
		return utilizador;
	}

	public void setUtilizador(String utilizador) {
		this.utilizador = utilizador;
	}

	public String getContacto() {
		return contacto;
	}

	public void setContacto(String contacto) {
		this.contacto = contacto;
	}
}
