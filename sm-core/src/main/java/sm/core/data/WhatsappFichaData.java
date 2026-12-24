package sm.core.data;

/**
 * Ficha (jogador ou staff) com os numeros completos, tal como guardados (desenho notificacoes-whatsapp v3 §4.1).
 * Unico DTO com numeros completos: so nas respostas ao super-utilizador, nunca em logs (sem toString).
 */
public class WhatsappFichaData {

	private String tipo;
	private int id;
	private String nome;
	private boolean inativo;
	private boolean editavel;
	private boolean daFichaAtleta;
	private String telemovel;
	private String estadoTelemovel;
	private String paiNome;
	private String paiTelemovel;
	private String estadoPaiTelemovel;
	private String maeNome;
	private String maeTelemovel;
	private String estadoMaeTelemovel;
	/** v3.1: so preenchidos nos membros jogadores de uma equipa (A9/A11/A12); opcoes efetivas e se ha excecao. */
	private Boolean contactoAtleta;
	private Boolean contactoPai;
	private Boolean contactoMae;
	private Boolean escolhaPropria;

	public WhatsappFichaData() {
	}

	public String getTipo() {
		return tipo;
	}

	public void setTipo(String tipo) {
		this.tipo = tipo;
	}

	public int getId() {
		return id;
	}

	public void setId(int id) {
		this.id = id;
	}

	public String getNome() {
		return nome;
	}

	public void setNome(String nome) {
		this.nome = nome;
	}

	public boolean isInativo() {
		return inativo;
	}

	public void setInativo(boolean inativo) {
		this.inativo = inativo;
	}

	public boolean isEditavel() {
		return editavel;
	}

	public void setEditavel(boolean editavel) {
		this.editavel = editavel;
	}

	public boolean isDaFichaAtleta() {
		return daFichaAtleta;
	}

	public void setDaFichaAtleta(boolean daFichaAtleta) {
		this.daFichaAtleta = daFichaAtleta;
	}

	public String getTelemovel() {
		return telemovel;
	}

	public void setTelemovel(String telemovel) {
		this.telemovel = telemovel;
	}

	public String getEstadoTelemovel() {
		return estadoTelemovel;
	}

	public void setEstadoTelemovel(String estadoTelemovel) {
		this.estadoTelemovel = estadoTelemovel;
	}

	public String getPaiNome() {
		return paiNome;
	}

	public void setPaiNome(String paiNome) {
		this.paiNome = paiNome;
	}

	public String getPaiTelemovel() {
		return paiTelemovel;
	}

	public void setPaiTelemovel(String paiTelemovel) {
		this.paiTelemovel = paiTelemovel;
	}

	public String getEstadoPaiTelemovel() {
		return estadoPaiTelemovel;
	}

	public void setEstadoPaiTelemovel(String estadoPaiTelemovel) {
		this.estadoPaiTelemovel = estadoPaiTelemovel;
	}

	public String getMaeNome() {
		return maeNome;
	}

	public void setMaeNome(String maeNome) {
		this.maeNome = maeNome;
	}

	public String getMaeTelemovel() {
		return maeTelemovel;
	}

	public void setMaeTelemovel(String maeTelemovel) {
		this.maeTelemovel = maeTelemovel;
	}

	public String getEstadoMaeTelemovel() {
		return estadoMaeTelemovel;
	}

	public void setEstadoMaeTelemovel(String estadoMaeTelemovel) {
		this.estadoMaeTelemovel = estadoMaeTelemovel;
	}

	public Boolean getContactoAtleta() {
		return contactoAtleta;
	}

	public void setContactoAtleta(Boolean contactoAtleta) {
		this.contactoAtleta = contactoAtleta;
	}

	public Boolean getContactoPai() {
		return contactoPai;
	}

	public void setContactoPai(Boolean contactoPai) {
		this.contactoPai = contactoPai;
	}

	public Boolean getContactoMae() {
		return contactoMae;
	}

	public void setContactoMae(Boolean contactoMae) {
		this.contactoMae = contactoMae;
	}

	public Boolean getEscolhaPropria() {
		return escolhaPropria;
	}

	public void setEscolhaPropria(Boolean escolhaPropria) {
		this.escolhaPropria = escolhaPropria;
	}
}
