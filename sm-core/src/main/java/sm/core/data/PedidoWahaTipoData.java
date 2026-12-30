package sm.core.data;

/**
 * Pedido de setWahaTipo (desenho whatsapp-waha-notificacoes §4.1, T2). O modelo nunca e registado.
 */
public class PedidoWahaTipoData {

	private String tipo;
	private String canal;
	private String modelo;
	private Integer idSessao;
	private Boolean staffTreinadores;
	private Boolean staffAdmins;

	public PedidoWahaTipoData() {
	}

	public String getTipo() {
		return tipo;
	}

	public void setTipo(String tipo) {
		this.tipo = tipo;
	}

	public String getCanal() {
		return canal;
	}

	public void setCanal(String canal) {
		this.canal = canal;
	}

	public String getModelo() {
		return modelo;
	}

	public void setModelo(String modelo) {
		this.modelo = modelo;
	}

	public Integer getIdSessao() {
		return idSessao;
	}

	public void setIdSessao(Integer idSessao) {
		this.idSessao = idSessao;
	}

	public Boolean getStaffTreinadores() {
		return staffTreinadores;
	}

	public void setStaffTreinadores(Boolean staffTreinadores) {
		this.staffTreinadores = staffTreinadores;
	}

	public Boolean getStaffAdmins() {
		return staffAdmins;
	}

	public void setStaffAdmins(Boolean staffAdmins) {
		this.staffAdmins = staffAdmins;
	}
}
