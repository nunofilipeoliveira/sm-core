package sm.core.data;

/**
 * Silencio e reenvio manual por clube (desenho whatsapp-waha-notificacoes §4.1, T1/T3). Horas HH:MM (Lisboa).
 */
public class WahaConfigData {

	private Boolean silencio;
	private String silencioInicio;
	private String silencioFim;
	private Boolean reenvioManual;
	private boolean emSilencioAgora;
	private String alteradoPor;
	private String dataAlteracao;

	public WahaConfigData() {
	}

	public Boolean getSilencio() {
		return silencio;
	}

	public void setSilencio(Boolean silencio) {
		this.silencio = silencio;
	}

	public String getSilencioInicio() {
		return silencioInicio;
	}

	public void setSilencioInicio(String silencioInicio) {
		this.silencioInicio = silencioInicio;
	}

	public String getSilencioFim() {
		return silencioFim;
	}

	public void setSilencioFim(String silencioFim) {
		this.silencioFim = silencioFim;
	}

	public Boolean getReenvioManual() {
		return reenvioManual;
	}

	public void setReenvioManual(Boolean reenvioManual) {
		this.reenvioManual = reenvioManual;
	}

	public boolean isEmSilencioAgora() {
		return emSilencioAgora;
	}

	public void setEmSilencioAgora(boolean emSilencioAgora) {
		this.emSilencioAgora = emSilencioAgora;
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
