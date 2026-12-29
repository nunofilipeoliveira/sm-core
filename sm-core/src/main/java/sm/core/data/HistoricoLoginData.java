package sm.core.data;

public class HistoricoLoginData {

	private String nome;
	private String dataHistorico;
	private String tenant_name;
	// PALAVRA_PASSE ou PASSKEY (logins.metodo, V27)
	private String metodo;
	// Nome da pessoa (utilizadores.nome); null se a conta ja nao existir
	private String nomeUtilizador;

	public String getNomeUtilizador() {
		return nomeUtilizador;
	}

	public void setNomeUtilizador(String nomeUtilizador) {
		this.nomeUtilizador = nomeUtilizador;
	}

	public String getMetodo() {
		return metodo;
	}

	public void setMetodo(String metodo) {
		this.metodo = metodo;
	}

	public HistoricoLoginData(String nome, java.sql.Timestamp timestamp, String tenant_name) {
		super();
		this.nome = nome;
		this.dataHistorico = timestamp.toString();
		this.tenant_name = tenant_name;

	}

	public String getNome() {
		return nome;
	}

	public void setNome(String nome) {
		this.nome = nome;
	}

	public String getDataHistorico() {
		return dataHistorico;
	}

	public void setDataHistorico(String dataHistorico) {
		this.dataHistorico = dataHistorico;
	}

	public String getTenant_name() {
		return tenant_name;
	}

	public void setTenant_name(String tenant_name) {
		this.tenant_name = tenant_name;
	}

}
