package sm.core.data;

/**
 * Pedido de reenviarWahaEnvios (desenho whatsapp-waha-notificacoes §4.1, T5): idEnvio ou idEvento.
 */
public class PedidoWahaReenvioData {

	private Integer idEnvio;
	private Integer idEvento;

	public PedidoWahaReenvioData() {
	}

	public Integer getIdEnvio() {
		return idEnvio;
	}

	public void setIdEnvio(Integer idEnvio) {
		this.idEnvio = idEnvio;
	}

	public Integer getIdEvento() {
		return idEvento;
	}

	public void setIdEvento(Integer idEvento) {
		this.idEvento = idEvento;
	}
}
