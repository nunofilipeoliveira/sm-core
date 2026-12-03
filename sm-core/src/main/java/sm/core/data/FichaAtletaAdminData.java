package sm.core.data;

import java.util.ArrayList;
import java.util.List;

/** Linha da pagina Administracao > Atletas: estado de acesso + ficha (ativos e inativos). */
public class FichaAtletaAdminData extends AcessoAtletaData {
	public String nome;
	public String nomeCompleto;
	public int dataNascimento;
	public int nif;
	public int licenca;
	/** "1" ativo, "0" inativo */
	public String estadoFicha;
	public Integer idUnificadoEm;
	public String nomeUnificadoEm;
	/** ids escalao_epoca da epoca ativa */
	public List<Integer> equipas = new ArrayList<>();
	/** ids de possiveis duplicados (criterio da importacao), sem unificados */
	public List<Integer> duplicados = new ArrayList<>();

	public FichaAtletaAdminData() {
	}
}
