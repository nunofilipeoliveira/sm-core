package sm.core.data;

import java.util.ArrayList;
import java.util.List;

/**
 * Configuracao das notificacoes pela WAHA (desenho whatsapp-waha-notificacoes §4.1, T1).
 */
public class WahaNotificacoesData {

	private WahaConfigData config;
	private List<WahaTipoData> tipos = new ArrayList<>();
	private boolean semDestinatarios;
	private int treinadoresSemNumero;
	private int adminsSemNumero;
	private String clube;
	private String link;
	private List<WahaEscalaoData> escaloes = new ArrayList<>();

	public WahaNotificacoesData() {
	}

	public WahaConfigData getConfig() {
		return config;
	}

	public void setConfig(WahaConfigData config) {
		this.config = config;
	}

	public List<WahaTipoData> getTipos() {
		return tipos;
	}

	public void setTipos(List<WahaTipoData> tipos) {
		this.tipos = tipos;
	}

	public boolean isSemDestinatarios() {
		return semDestinatarios;
	}

	public void setSemDestinatarios(boolean semDestinatarios) {
		this.semDestinatarios = semDestinatarios;
	}

	public int getTreinadoresSemNumero() {
		return treinadoresSemNumero;
	}

	public void setTreinadoresSemNumero(int treinadoresSemNumero) {
		this.treinadoresSemNumero = treinadoresSemNumero;
	}

	public int getAdminsSemNumero() {
		return adminsSemNumero;
	}

	public void setAdminsSemNumero(int adminsSemNumero) {
		this.adminsSemNumero = adminsSemNumero;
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

	public List<WahaEscalaoData> getEscaloes() {
		return escaloes;
	}

	public void setEscaloes(List<WahaEscalaoData> escaloes) {
		this.escaloes = escaloes;
	}
}
