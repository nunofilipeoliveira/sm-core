package sm.core.data;

import java.util.ArrayList;

/**
 * Associacao de uma conta existente a uma ficha de staff: linha da lista de fichas
 * associaveis, pre-visualizacao, resultado de associar e de desassociar.
 */
public class AssociacaoStaffData {

	public Integer idStaff;
	public String nomeStaff;
	public String emailStaff;
	/** funcoes na epoca ativa, separadas por ", " */
	public String funcoes;
	public Integer idUtilizador;
	public String perfilAntes;
	public String perfilDepois;
	/** "escalao (epoca)", todas as epocas */
	public ArrayList<String> equipasAntes;
	public ArrayList<String> equipasDepois;

	public AssociacaoStaffData() {
	}
}
