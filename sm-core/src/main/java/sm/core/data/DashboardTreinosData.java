package sm.core.data;

import java.util.ArrayList;
import java.util.List;

/**
 * Resumo de treinos do dashboard (dashboard-treinos, desenho §4.1). Datas em yyyymmdd;
 * percentagens com 1 casa, {@code null} = sem denominador.
 */
public class DashboardTreinosData {

	private String periodo;
	private int hoje;
	private int dataInicio;
	private int dataFim;
	private String granularidade;
	private int sessoes;
	private int presentes;
	private int avisou;
	private int naoAvisou;
	private int lesao;
	private Double assiduidade;
	private Double variacaoAssiduidade;
	private Double mediaAtletas;
	private Double faltasSemAviso;
	private int semanas;
	private int semanasSemTreino;
	private Double treinosPorSemana;
	private Double variacaoTreinosPorSemana;
	private List<Ponto> tendencia = new ArrayList<>();
	private List<Sessao> ultimasSessoes = new ArrayList<>();
	private List<Alerta> alertas = new ArrayList<>();

	/** Ponto da tendencia (semana ou mes). */
	public static class Ponto {
		private int inicio;
		private int fim;
		private int sessoes;
		private Double assiduidade;

		public int getInicio() {
			return inicio;
		}

		public void setInicio(int inicio) {
			this.inicio = inicio;
		}

		public int getFim() {
			return fim;
		}

		public void setFim(int fim) {
			this.fim = fim;
		}

		public int getSessoes() {
			return sessoes;
		}

		public void setSessoes(int sessoes) {
			this.sessoes = sessoes;
		}

		public Double getAssiduidade() {
			return assiduidade;
		}

		public void setAssiduidade(Double assiduidade) {
			this.assiduidade = assiduidade;
		}
	}

	/** Sessao de treino (linha de presencas) do periodo. */
	public static class Sessao {
		private int id;
		private int data;
		private String hora;
		private int presentes;
		private int registos;
		private Double assiduidade;

		public int getId() {
			return id;
		}

		public void setId(int id) {
			this.id = id;
		}

		public int getData() {
			return data;
		}

		public void setData(int data) {
			this.data = data;
		}

		public String getHora() {
			return hora;
		}

		public void setHora(String hora) {
			this.hora = hora;
		}

		public int getPresentes() {
			return presentes;
		}

		public void setPresentes(int presentes) {
			this.presentes = presentes;
		}

		public int getRegistos() {
			return registos;
		}

		public void setRegistos(int registos) {
			this.registos = registos;
		}

		public Double getAssiduidade() {
			return assiduidade;
		}

		public void setAssiduidade(Double assiduidade) {
			this.assiduidade = assiduidade;
		}
	}

	/** Atleta em alerta (R17); sem motivos. */
	public static class Alerta {
		private int idJogador;
		private String nome;
		private int faltasSeguidas;
		private int faltasSemAviso;
		private Double assiduidade;
		private int registosPeriodo;
		private Integer lesaoDesde;
		private Integer indisponivelAte;
		private String categoria;

		public int getIdJogador() {
			return idJogador;
		}

		public void setIdJogador(int idJogador) {
			this.idJogador = idJogador;
		}

		public String getNome() {
			return nome;
		}

		public void setNome(String nome) {
			this.nome = nome;
		}

		public int getFaltasSeguidas() {
			return faltasSeguidas;
		}

		public void setFaltasSeguidas(int faltasSeguidas) {
			this.faltasSeguidas = faltasSeguidas;
		}

		public int getFaltasSemAviso() {
			return faltasSemAviso;
		}

		public void setFaltasSemAviso(int faltasSemAviso) {
			this.faltasSemAviso = faltasSemAviso;
		}

		public Double getAssiduidade() {
			return assiduidade;
		}

		public void setAssiduidade(Double assiduidade) {
			this.assiduidade = assiduidade;
		}

		public int getRegistosPeriodo() {
			return registosPeriodo;
		}

		public void setRegistosPeriodo(int registosPeriodo) {
			this.registosPeriodo = registosPeriodo;
		}

		public Integer getLesaoDesde() {
			return lesaoDesde;
		}

		public void setLesaoDesde(Integer lesaoDesde) {
			this.lesaoDesde = lesaoDesde;
		}

		public Integer getIndisponivelAte() {
			return indisponivelAte;
		}

		public void setIndisponivelAte(Integer indisponivelAte) {
			this.indisponivelAte = indisponivelAte;
		}

		public String getCategoria() {
			return categoria;
		}

		public void setCategoria(String categoria) {
			this.categoria = categoria;
		}
	}

	public String getPeriodo() {
		return periodo;
	}

	public void setPeriodo(String periodo) {
		this.periodo = periodo;
	}

	public int getHoje() {
		return hoje;
	}

	public void setHoje(int hoje) {
		this.hoje = hoje;
	}

	public int getDataInicio() {
		return dataInicio;
	}

	public void setDataInicio(int dataInicio) {
		this.dataInicio = dataInicio;
	}

	public int getDataFim() {
		return dataFim;
	}

	public void setDataFim(int dataFim) {
		this.dataFim = dataFim;
	}

	public String getGranularidade() {
		return granularidade;
	}

	public void setGranularidade(String granularidade) {
		this.granularidade = granularidade;
	}

	public int getSessoes() {
		return sessoes;
	}

	public void setSessoes(int sessoes) {
		this.sessoes = sessoes;
	}

	public int getPresentes() {
		return presentes;
	}

	public void setPresentes(int presentes) {
		this.presentes = presentes;
	}

	public int getAvisou() {
		return avisou;
	}

	public void setAvisou(int avisou) {
		this.avisou = avisou;
	}

	public int getNaoAvisou() {
		return naoAvisou;
	}

	public void setNaoAvisou(int naoAvisou) {
		this.naoAvisou = naoAvisou;
	}

	public int getLesao() {
		return lesao;
	}

	public void setLesao(int lesao) {
		this.lesao = lesao;
	}

	public Double getAssiduidade() {
		return assiduidade;
	}

	public void setAssiduidade(Double assiduidade) {
		this.assiduidade = assiduidade;
	}

	public Double getVariacaoAssiduidade() {
		return variacaoAssiduidade;
	}

	public void setVariacaoAssiduidade(Double variacaoAssiduidade) {
		this.variacaoAssiduidade = variacaoAssiduidade;
	}

	public Double getMediaAtletas() {
		return mediaAtletas;
	}

	public void setMediaAtletas(Double mediaAtletas) {
		this.mediaAtletas = mediaAtletas;
	}

	public Double getFaltasSemAviso() {
		return faltasSemAviso;
	}

	public void setFaltasSemAviso(Double faltasSemAviso) {
		this.faltasSemAviso = faltasSemAviso;
	}

	public int getSemanas() {
		return semanas;
	}

	public void setSemanas(int semanas) {
		this.semanas = semanas;
	}

	public int getSemanasSemTreino() {
		return semanasSemTreino;
	}

	public void setSemanasSemTreino(int semanasSemTreino) {
		this.semanasSemTreino = semanasSemTreino;
	}

	public Double getTreinosPorSemana() {
		return treinosPorSemana;
	}

	public void setTreinosPorSemana(Double treinosPorSemana) {
		this.treinosPorSemana = treinosPorSemana;
	}

	public Double getVariacaoTreinosPorSemana() {
		return variacaoTreinosPorSemana;
	}

	public void setVariacaoTreinosPorSemana(Double variacaoTreinosPorSemana) {
		this.variacaoTreinosPorSemana = variacaoTreinosPorSemana;
	}

	public List<Ponto> getTendencia() {
		return tendencia;
	}

	public void setTendencia(List<Ponto> tendencia) {
		this.tendencia = tendencia;
	}

	public List<Sessao> getUltimasSessoes() {
		return ultimasSessoes;
	}

	public void setUltimasSessoes(List<Sessao> ultimasSessoes) {
		this.ultimasSessoes = ultimasSessoes;
	}

	public List<Alerta> getAlertas() {
		return alertas;
	}

	public void setAlertas(List<Alerta> alertas) {
		this.alertas = alertas;
	}
}
