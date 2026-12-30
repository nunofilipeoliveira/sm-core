package sm.core.data;

/**
 * Pedido de enviarWahaTeste (desenho whatsapp-waha §4.1). Nunca registado (tem numero e texto).
 */
public class PedidoWahaTesteData {

	private Integer idSessao;
	private String numero;
	private String texto;

	public PedidoWahaTesteData() {
	}

	public Integer getIdSessao() {
		return idSessao;
	}

	public void setIdSessao(Integer idSessao) {
		this.idSessao = idSessao;
	}

	public String getNumero() {
		return numero;
	}

	public void setNumero(String numero) {
		this.numero = numero;
	}

	public String getTexto() {
		return texto;
	}

	public void setTexto(String texto) {
		this.texto = texto;
	}
}
