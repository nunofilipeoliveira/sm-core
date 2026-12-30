package sm.core.data;

import java.util.ArrayList;
import java.util.List;

/**
 * Estado do servidor WAHA e sessoes ativas do tenant (desenho whatsapp-waha §4.1). Nunca leva URL nem chave.
 */
public class WahaEstadoData {

	private String servidor;
	private String erro;
	private String versao;
	private String motor;
	private String tier;
	private boolean confirmacaoRececao;
	private List<WahaSessaoData> sessoes = new ArrayList<>();

	public WahaEstadoData() {
	}

	public String getServidor() {
		return servidor;
	}

	public void setServidor(String servidor) {
		this.servidor = servidor;
	}

	public String getErro() {
		return erro;
	}

	public void setErro(String erro) {
		this.erro = erro;
	}

	public String getVersao() {
		return versao;
	}

	public void setVersao(String versao) {
		this.versao = versao;
	}

	public String getMotor() {
		return motor;
	}

	public void setMotor(String motor) {
		this.motor = motor;
	}

	public String getTier() {
		return tier;
	}

	public void setTier(String tier) {
		this.tier = tier;
	}

	public boolean isConfirmacaoRececao() {
		return confirmacaoRececao;
	}

	public void setConfirmacaoRececao(boolean confirmacaoRececao) {
		this.confirmacaoRececao = confirmacaoRececao;
	}

	public List<WahaSessaoData> getSessoes() {
		return sessoes;
	}

	public void setSessoes(List<WahaSessaoData> sessoes) {
		this.sessoes = sessoes;
	}
}
