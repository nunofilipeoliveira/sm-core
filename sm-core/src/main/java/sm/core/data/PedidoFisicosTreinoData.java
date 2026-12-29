package sm.core.data;

import java.util.List;

/**
 * treinador-ve-rascunho (T1): corpo de gravarFisicosTreino. Lista completa dos fisicos do treino
 * (id 0 = novo; um fisico atual ausente da lista = removido; lista vazia = remove todos).
 */
public class PedidoFisicosTreinoData {

	private Integer versao;
	private List<FisicoStaffData> fisicos;

	public PedidoFisicosTreinoData() {
	}

	public Integer getVersao() {
		return versao;
	}

	public void setVersao(Integer versao) {
		this.versao = versao;
	}

	public List<FisicoStaffData> getFisicos() {
		return fisicos;
	}

	public void setFisicos(List<FisicoStaffData> fisicos) {
		this.fisicos = fisicos;
	}
}
