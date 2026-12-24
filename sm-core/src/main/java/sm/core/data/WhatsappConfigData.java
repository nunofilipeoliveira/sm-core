package sm.core.data;

/** Estado do WhatsApp do clube (desenho notificacoes-whatsapp §4.1). Nunca leva token nem Phone Number ID. */
public class WhatsappConfigData {

	private boolean ativo;
	private boolean servidorConfigurado;
	private String clube;
	private String link;
	private String alteradoPor;
	private String dataAlteracao;

	public WhatsappConfigData() {
	}

	public boolean isAtivo() {
		return ativo;
	}

	public void setAtivo(boolean ativo) {
		this.ativo = ativo;
	}

	public boolean isServidorConfigurado() {
		return servidorConfigurado;
	}

	public void setServidorConfigurado(boolean servidorConfigurado) {
		this.servidorConfigurado = servidorConfigurado;
	}

	public String getClube() {
		return clube;
	}

	public void setClube(String clube) {
		this.clube = clube;
	}

	public String getLink() {
		return link;
	}

	public void setLink(String link) {
		this.link = link;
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
}
