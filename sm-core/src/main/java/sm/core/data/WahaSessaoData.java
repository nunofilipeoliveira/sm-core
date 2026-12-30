package sm.core.data;

/**
 * Sessao WAHA de um tenant (desenho whatsapp-waha §4.1). qr so em getWahaEmparelhamento e codigo so em pedirWahaCodigo (respostas no-store).
 */
public class WahaSessaoData {

	private int id;
	private String nomeSessao;
	private String numero;
	private String numeroIndicado;
	private String nomeLigado;
	private boolean avisoNumero;
	private String estado;
	private String ultimoEstado;
	private String dataEstado;
	private String criadoPor;
	private String dataCriacao;
	private String qr;
	private String codigo;

	public WahaSessaoData() {
	}

	public int getId() {
		return id;
	}

	public void setId(int id) {
		this.id = id;
	}

	public String getNomeSessao() {
		return nomeSessao;
	}

	public void setNomeSessao(String nomeSessao) {
		this.nomeSessao = nomeSessao;
	}

	public String getNumero() {
		return numero;
	}

	public void setNumero(String numero) {
		this.numero = numero;
	}

	public String getNumeroIndicado() {
		return numeroIndicado;
	}

	public void setNumeroIndicado(String numeroIndicado) {
		this.numeroIndicado = numeroIndicado;
	}

	public String getNomeLigado() {
		return nomeLigado;
	}

	public void setNomeLigado(String nomeLigado) {
		this.nomeLigado = nomeLigado;
	}

	public boolean isAvisoNumero() {
		return avisoNumero;
	}

	public void setAvisoNumero(boolean avisoNumero) {
		this.avisoNumero = avisoNumero;
	}

	public String getEstado() {
		return estado;
	}

	public void setEstado(String estado) {
		this.estado = estado;
	}

	public String getUltimoEstado() {
		return ultimoEstado;
	}

	public void setUltimoEstado(String ultimoEstado) {
		this.ultimoEstado = ultimoEstado;
	}

	public String getDataEstado() {
		return dataEstado;
	}

	public void setDataEstado(String dataEstado) {
		this.dataEstado = dataEstado;
	}

	public String getCriadoPor() {
		return criadoPor;
	}

	public void setCriadoPor(String criadoPor) {
		this.criadoPor = criadoPor;
	}

	public String getDataCriacao() {
		return dataCriacao;
	}

	public void setDataCriacao(String dataCriacao) {
		this.dataCriacao = dataCriacao;
	}

	public String getQr() {
		return qr;
	}

	public void setQr(String qr) {
		this.qr = qr;
	}

	public String getCodigo() {
		return codigo;
	}

	public void setCodigo(String codigo) {
		this.codigo = codigo;
	}
}
