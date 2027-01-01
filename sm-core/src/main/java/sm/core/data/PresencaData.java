package sm.core.data;

import java.util.ArrayList;

public class PresencaData {

	/**
	 * Construtor por omissão. Necessário para o Jackson conseguir desserializar o
	 * JSON enviado pelo frontend (PUT /sm/presenca e PUT /sm/updatepresenca).
	 * As listas são inicializadas vazias para evitar NullPointerException nos
	 * helpers quando o JSON não incluir jogadoresPresenca/staffPresenca.
	 */
	public PresencaData() {
		super();
		this.jogadoresPresenca = new ArrayList<PresencaJogadorData>();
		this.staffPresenca = new ArrayList<PresencaStaffData>();
	}

	public PresencaData(int id, int data, String hora, int id_escalao, String escalao_descricao, String data_criacao,
			int id_utilizador_criacao, String user_criacao) {
		super();
		this.id = id;
		this.data = data;
		this.hora = hora;
		this.id_escalao = id_escalao;
		this.escalao_descricao = escalao_descricao;
		this.data_criacao = data_criacao;
		this.id_utilizador_criacao = id_utilizador_criacao;
		this.user_criacao = user_criacao;
		// Inicializa as listas para evitar que fiquem a null quando ainda não foram
		// adicionados jogadores/staff (ex.: presença sem staff). Sem isto o JSON
		// devolvido pelo WS (loadPresencasbyID) continha "staffPresenca": null, o que
		// causava "Cannot read properties of null (reading 'map')" no frontend ao
		// gravar a edição (PresencaService.updatePresenca).
		this.jogadoresPresenca = new ArrayList<PresencaJogadorData>();
		this.staffPresenca = new ArrayList<PresencaStaffData>();
	}

	private int id;
	private int data;
	private String hora;
	private int id_escalao;
	private String escalao_descricao;
	private String data_criacao;
	private int id_utilizador_criacao;

	public ArrayList<PresencaJogadorData> getJogadoresPresenca() {
		return jogadoresPresenca;
	}

	public void setJogadoresPresenca(ArrayList<PresencaJogadorData> jogadoresPresenca) {
		this.jogadoresPresenca = jogadoresPresenca;
	}

	private String user_criacao;
	private ArrayList<PresencaJogadorData> jogadoresPresenca;
	private ArrayList<PresencaStaffData> staffPresenca;
	/** presenca-fisico: fisicos ligados ao treino da presenca (idFisico, horaInicio, horas, posicao, participantes, excluidos) */
	private java.util.List<java.util.Map<String, Object>> fisicos;

	public java.util.List<java.util.Map<String, Object>> getFisicos() { return fisicos; }
	public void setFisicos(java.util.List<java.util.Map<String, Object>> fisicos) { this.fisicos = fisicos; }

	public ArrayList<PresencaStaffData> getStaffPresenca() {
		return staffPresenca;
	}

	public void setStaffPresenca(ArrayList<PresencaStaffData> staffPresenca) {
		this.staffPresenca = staffPresenca;
	}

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

	public int getId_escalao() {
		return id_escalao;
	}

	public void setId_escalao(int id_escalao) {
		this.id_escalao = id_escalao;
	}

	public String getEscalao_descricao() {
		return escalao_descricao;
	}

	public void setEscalao_descricao(String escalao_descricao) {
		this.escalao_descricao = escalao_descricao;
	}

	public String getData_criacao() {
		return data_criacao;
	}

	public void setData_criacao(String data_criacao) {
		this.data_criacao = data_criacao;
	}

	public int getId_utilizador_criacao() {
		return id_utilizador_criacao;
	}

	public void setId_utilizador_criacao(int id_utilizador_criacao) {
		this.id_utilizador_criacao = id_utilizador_criacao;
	}

	public String getUser_criacao() {
		return user_criacao;
	}

	public void setUser_criacao(String user_criacao) {
		this.user_criacao = user_criacao;
	}

	public void addJogador(int idjogador, String nome, String estado, String motivo) {
		if (this.jogadoresPresenca == null) {
			this.jogadoresPresenca = new ArrayList<PresencaJogadorData>();
		}

		this.jogadoresPresenca.add(new PresencaJogadorData(idjogador, nome, estado, motivo));
	}

	public PresencaJogadorData addJogador(int idjogador, String nome, String estado, String motivo, Integer classificacao) {
		if (this.jogadoresPresenca == null) {
			this.jogadoresPresenca = new ArrayList<PresencaJogadorData>();
		}

		PresencaJogadorData jogador = new PresencaJogadorData(idjogador, nome, estado, motivo, classificacao);
		this.jogadoresPresenca.add(jogador);
		return jogador;
	}

	public void addStaff(int idstaff, String nome, String estado, String motivo) {
		if (this.staffPresenca == null) {
			this.staffPresenca = new ArrayList<PresencaStaffData>();
		}

		this.staffPresenca.add(new PresencaStaffData(idstaff, nome, estado, motivo));
	}

}
