package sm.core.data;

import java.util.ArrayList;
import java.util.List;

/** Pre-visualizacao da unificacao de duas fichas de atleta. */
public class UnificacaoPreviewData {

	public static class Ficha {
		public int id;
		public String nome;
		public String estado;
		public Integer idUnificadoEm;
		public boolean temStaff;
	}

	public static class Equipa {
		public int idEquipa;
		public String nome;
		public String epoca;
		public boolean epocaAtual;
		/** AMBOS / PRINCIPAL / SECUNDARIO */
		public String origem;
	}

	public static class Contagem {
		public String tabela;
		public String rotulo;
		public int mover;
		public int descartar;
	}

	public static class Conflito {
		/** PRESENCA / JOGO / TREINO / SUBSTITUICAO */
		public String tipo;
		public int id;
		public String descricao;
	}

	public static class Campo {
		public String campo;
		public String rotulo;
		public String principal;
		public String secundario;
		/** "P" ou "S" */
		public String sugestao;
		public boolean juntar;
	}

	public static class Conta {
		public int idUtilizador;
		public String user;
		/** ATIVA / DESATIVADA / AGUARDA_PASSWORD */
		public String estado;
	}

	public Ficha principal;
	public Ficha secundario;
	public List<Equipa> equipas = new ArrayList<>();
	public List<Contagem> contagens = new ArrayList<>();
	public List<Conflito> conflitos = new ArrayList<>();
	public List<Campo> campos = new ArrayList<>();
	public Conta contaPrincipal;
	public Conta contaSecundario;
	public int convitesSecundario;
	public List<String> avisos = new ArrayList<>();
	public List<String> bloqueios = new ArrayList<>();

	public UnificacaoPreviewData() {
	}
}
