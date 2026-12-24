package sm.core.data;

/** Pedido de edicao dos numeros (A10). Campos de numero: null = nao mexer; vazio = apagar. Sem toString. */
public class PedidoWhatsappTelemovelData {

	private String tipo;
	private int id;
	private String telemovel;
	private String paiTelemovel;
	private String maeTelemovel;

	public PedidoWhatsappTelemovelData() {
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

	public String getTelemovel() {
		return telemovel;
	}

	public void setTelemovel(String telemovel) {
		this.telemovel = telemovel;
	}

	public String getPaiTelemovel() {
		return paiTelemovel;
	}

	public void setPaiTelemovel(String paiTelemovel) {
		this.paiTelemovel = paiTelemovel;
	}

	public String getMaeTelemovel() {
		return maeTelemovel;
	}

	public void setMaeTelemovel(String maeTelemovel) {
		this.maeTelemovel = maeTelemovel;
	}
}
