package sm.core.data;

import java.util.List;
import java.util.Map;

/**
 * Um tipo de mensagem e a sua configuracao (desenho whatsapp-waha-notificacoes §4.1). staffTreinadores/staffAdmins so com publico STAFF.
 */
public class WahaTipoData {

	private String tipo;
	private String rotulo;
	private String publico;
	private String canal;
	private boolean permiteMeta;
	private String modelo;
	private String modeloSugerido;
	private List<String> variaveis;
	private Map<String, String> exemplos;
	private Boolean staffTreinadores;
	private Boolean staffAdmins;
	private List<Integer> escaloesTreinadores;
	private Integer idSessao;
	private String sessaoNumero;
	private String sessaoEstado;
	private boolean sessaoRemovida;
	private String alteradoPor;
	private String dataAlteracao;

	public WahaTipoData() {
	}

	public String getTipo() {
		return tipo;
	}

	public void setTipo(String tipo) {
		this.tipo = tipo;
	}

	public String getRotulo() {
		return rotulo;
	}

	public void setRotulo(String rotulo) {
		this.rotulo = rotulo;
	}

	public String getPublico() {
		return publico;
	}

	public void setPublico(String publico) {
		this.publico = publico;
	}

	public String getCanal() {
		return canal;
	}

	public void setCanal(String canal) {
		this.canal = canal;
	}

	public boolean isPermiteMeta() {
		return permiteMeta;
	}

	public void setPermiteMeta(boolean permiteMeta) {
		this.permiteMeta = permiteMeta;
	}

	public String getModelo() {
		return modelo;
	}

	public void setModelo(String modelo) {
		this.modelo = modelo;
	}

	public String getModeloSugerido() {
		return modeloSugerido;
	}

	public void setModeloSugerido(String modeloSugerido) {
		this.modeloSugerido = modeloSugerido;
	}

	public List<String> getVariaveis() {
		return variaveis;
	}

	public void setVariaveis(List<String> variaveis) {
		this.variaveis = variaveis;
	}

	public Map<String, String> getExemplos() {
		return exemplos;
	}

	public void setExemplos(Map<String, String> exemplos) {
		this.exemplos = exemplos;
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

	public Integer getIdSessao() {
		return idSessao;
	}

	public void setIdSessao(Integer idSessao) {
		this.idSessao = idSessao;
	}

	public String getSessaoNumero() {
		return sessaoNumero;
	}

	public void setSessaoNumero(String sessaoNumero) {
		this.sessaoNumero = sessaoNumero;
	}

	public String getSessaoEstado() {
		return sessaoEstado;
	}

	public void setSessaoEstado(String sessaoEstado) {
		this.sessaoEstado = sessaoEstado;
	}

	public boolean isSessaoRemovida() {
		return sessaoRemovida;
	}

	public void setSessaoRemovida(boolean sessaoRemovida) {
		this.sessaoRemovida = sessaoRemovida;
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

	/** So tipos de staff; vazio = todas as equipas (desenho whatsapp-waha-equipas-treinadores B3). */
	public List<Integer> getEscaloesTreinadores() {
		return escaloesTreinadores;
	}

	public void setEscaloesTreinadores(List<Integer> escaloesTreinadores) {
		this.escaloesTreinadores = escaloesTreinadores;
	}
}
