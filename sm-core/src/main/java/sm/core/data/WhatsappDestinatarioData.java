package sm.core.data;

/** Entrada da lista de destinatarios do WhatsApp (desenho notificacoes-whatsapp §4.1). No pedido so contam tipo, idReferencia e as opcoes de contacto. */
public class WhatsappDestinatarioData {

	private int id;
	private String tipo;
	private int idReferencia;
	private String nome;
	private String numeroMascarado;
	private boolean numeroValido;
	private boolean inativo;
	private boolean epocaAnterior;
	private boolean removido;
	private Integer membros;
	private Integer membrosSemNumero;
	/** v3: opcoes de contacto (null em STAFF). */
	private Boolean contactoAtleta;
	private Boolean contactoPai;
	private Boolean contactoMae;
	/** v3: so equipa, contactos selecionados sem numero valido (Q30). */
	private Integer contactosSemNumero;
	private String alteradoPor;
	private String dataAlteracao;
	/** v3: numeros completos (JOGADOR/STAFF); null em EQUIPA ou removido. */
	private WhatsappFichaData ficha;

	public WhatsappDestinatarioData() {
	}

	public int getId() {
		return id;
	}

	public void setId(int id) {
		this.id = id;
	}

	public String getTipo() {
		return tipo;
	}

	public void setTipo(String tipo) {
		this.tipo = tipo;
	}

	public int getIdReferencia() {
		return idReferencia;
	}

	public void setIdReferencia(int idReferencia) {
		this.idReferencia = idReferencia;
	}

	public String getNome() {
		return nome;
	}

	public void setNome(String nome) {
		this.nome = nome;
	}

	public String getNumeroMascarado() {
		return numeroMascarado;
	}

	public void setNumeroMascarado(String numeroMascarado) {
		this.numeroMascarado = numeroMascarado;
	}

	public boolean isNumeroValido() {
		return numeroValido;
	}

	public void setNumeroValido(boolean numeroValido) {
		this.numeroValido = numeroValido;
	}

	public boolean isInativo() {
		return inativo;
	}

	public void setInativo(boolean inativo) {
		this.inativo = inativo;
	}

	public boolean isEpocaAnterior() {
		return epocaAnterior;
	}

	public void setEpocaAnterior(boolean epocaAnterior) {
		this.epocaAnterior = epocaAnterior;
	}

	public boolean isRemovido() {
		return removido;
	}

	public void setRemovido(boolean removido) {
		this.removido = removido;
	}

	public Integer getMembros() {
		return membros;
	}

	public void setMembros(Integer membros) {
		this.membros = membros;
	}

	public Integer getMembrosSemNumero() {
		return membrosSemNumero;
	}

	public void setMembrosSemNumero(Integer membrosSemNumero) {
		this.membrosSemNumero = membrosSemNumero;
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

	public Integer getContactosSemNumero() {
		return contactosSemNumero;
	}

	public void setContactosSemNumero(Integer contactosSemNumero) {
		this.contactosSemNumero = contactosSemNumero;
	}

	public String getAlteradoPor() {
		return alteradoPor;
	}

	public void setAlteradoPor(String alteradoPor) {
		this.alteradoPor = alteradoPor;
	}

	public String getDataAlteracao() {
		return dataAlteracao;
	}

	public void setDataAlteracao(String dataAlteracao) {
		this.dataAlteracao = dataAlteracao;
	}

	public WhatsappFichaData getFicha() {
		return ficha;
	}

	public void setFicha(WhatsappFichaData ficha) {
		this.ficha = ficha;
	}
}
