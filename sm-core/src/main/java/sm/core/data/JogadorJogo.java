package sm.core.data;

public class JogadorJogo {
    
private int id_jogador;
private String nome;
private boolean capitao;
private int numero;
private int amarelo;
private int azul;
private int vermelho;
private int golos_p;
private int golos_ld;
private int golos_pp;
private int golos_up;
private int golos_normal;
private int golos_s_p;
private int golos_s_ld;
private int golos_s_up;
private int golos_s_pp;
private int golos_s_normal;
private String estado;
private String obs;
    private int faltas;
    private int assistencias;
    private int recuperacoes_bola;
    private int perdas_bola;
    private int remates;
private int penalty_falhado;
private int penalty_defesa;
private int ld_falhado;
private int ld_defesa;
private String licenca;
private boolean gr;

    // Campos do modo cronómetro / timeline
    private boolean titular;
    private boolean emCampo;
    private Integer excluidoAteSegundos;
    private int tempoJogoSegundos;

    /**
     * Construtor leve usado pelas funcionalidades do modo cronómetro
     * (config do jogo, estado em campo, tempos de jogo).
     */
    public JogadorJogo(int id_jogador, String nome, boolean titular, boolean emCampo, Integer excluidoAteSegundos,
            int tempoJogoSegundos) {
        this.id_jogador = id_jogador;
        this.nome = nome;
        this.titular = titular;
        this.emCampo = emCampo;
        this.excluidoAteSegundos = excluidoAteSegundos;
        this.tempoJogoSegundos = tempoJogoSegundos;
    }

    /**
     * Construtor padrão necessário para o Jackson (desserialização JSON).
     */
    public JogadorJogo() {
    }

public JogadorJogo(int id_jogador, String nome, boolean capitao, int numero, int amarelo, int azul, int vermelho, int golos_p, int golos_ld,
        int golos_pp, int golos_up, int golos_normal, int golos_s_p, int golos_s_ld, int golos_s_up, int golos_s_pp,
        int golos_s_normal, String estado, String obs, int faltas, int assistencias, int recuperacoes_bola, int perdas_bola, int remates, int penalty_falhado, int penalty_defesa, int ld_falhado, int ld_defesa, String licenca, boolean gr) {
    this.id_jogador = id_jogador;
    this.nome = nome;
    this.capitao = capitao;
    this.numero = numero;
    this.amarelo = amarelo;
    this.azul = azul;
    this.vermelho = vermelho;
    this.golos_p = golos_p;
    this.golos_ld = golos_ld;
    this.golos_pp = golos_pp;
    this.golos_up = golos_up;
    this.golos_normal = golos_normal;
    this.golos_s_p = golos_s_p;
    this.golos_s_ld = golos_s_ld;
    this.golos_s_up = golos_s_up;
    this.golos_s_pp = golos_s_pp;
    this.golos_s_normal = golos_s_normal;
    this.estado = estado;
    this.obs = obs;
    this.faltas = faltas;
    this.assistencias = assistencias;
    this.recuperacoes_bola = recuperacoes_bola;
    this.perdas_bola = perdas_bola;
    this.remates = remates;
    this.penalty_falhado = penalty_falhado;
    this.penalty_defesa = penalty_defesa;
    this.ld_falhado = ld_falhado;
    this.ld_defesa = ld_defesa;
    this.licenca = licenca;
    this.gr = gr;
        }


        


public int getPenalty_falhado() {
    return penalty_falhado;
}





public void setPenalty_falhado(int penalty_falhado) {
    this.penalty_falhado = penalty_falhado;
}





public int getPenalty_defesa() {
    return penalty_defesa;
}





public void setPenalty_defesa(int penalty_defesa) {
    this.penalty_defesa = penalty_defesa;
}





public int getLd_falhado() {
    return ld_falhado;
}





public void setLd_falhado(int ld_falhado) {
    this.ld_falhado = ld_falhado;
}





public int getLd_defesa() {
    return ld_defesa;
}





public void setLd_defesa(int ld_defesa) {
    this.ld_defesa = ld_defesa;
}





public int getFaltas() {
    return faltas;
}





public void setFaltas(int faltas) {
    this.faltas = faltas;
}





public int getAssistencias() {
    return assistencias;
}





public void setAssistencias(int assistencias) {
    this.assistencias = assistencias;
}





public int getRecuperacoes_bola() {
    return recuperacoes_bola;
}





public void setRecuperacoes_bola(int recuperacoes_bola) {
    this.recuperacoes_bola = recuperacoes_bola;
}





public int getPerdas_bola() {
    return perdas_bola;
}





public void setPerdas_bola(int perdas_bola) {
    this.perdas_bola = perdas_bola;
}





public int getRemates() {
    return remates;
}





public void setRemates(int remates) {
    this.remates = remates;
}





public String getEstado() {
    return estado;
}



public void setEstado(String estado) {
    this.estado = estado;
}



public String getObs() {
    return obs;
}



public void setObs(String obs) {
    this.obs = obs;
}



public int getId_jogador() {
    return id_jogador;
}

public void setId_jogador(int id_jogador) {
    this.id_jogador = id_jogador;
}

public String getNome() {
    return nome;
}

public void setNome(String nome) {
    this.nome = nome;
}

public boolean getCapitao() {
    return capitao;
}

public void setCapitao(boolean capitao) {
    this.capitao = capitao;
}

public int getNumero() {
    return numero;
}

public void setNumero(int numero) {
    this.numero = numero;
}

public int getAmarelo() {
    return amarelo;
}

public void setAmarelo(int amarelo) {
    this.amarelo = amarelo;
}

public int getAzul() {
    return azul;
}

public void setAzul(int azul) {
    this.azul = azul;
}

public int getVermelho() {
    return vermelho;
}

public void setVermelho(int vermelho) {
    this.vermelho = vermelho;
}

public int getGolos_p() {
    return golos_p;
}

public void setGolos_p(int golos_p) {
    this.golos_p = golos_p;
}

public int getGolos_ld() {
    return golos_ld;
}

public void setGolos_ld(int golos_ld) {
    this.golos_ld = golos_ld;
}

public int getGolos_pp() {
    return golos_pp;
}

public void setGolos_pp(int golos_pp) {
    this.golos_pp = golos_pp;
}

public int getGolos_up() {
    return golos_up;
}

public void setGolos_up(int golos_up) {
    this.golos_up = golos_up;
}

public int getGolos_normal() {
    return golos_normal;
}

public void setGolos_normal(int golos_normal) {
    this.golos_normal = golos_normal;
}

public int getGolos_s_p() {
    return golos_s_p;
}

public void setGolos_s_p(int golos_s_p) {
    this.golos_s_p = golos_s_p;
}

public int getGolos_s_ld() {
    return golos_s_ld;
}

public void setGolos_s_ld(int golos_s_ld) {
    this.golos_s_ld = golos_s_ld;
}

public int getGolos_s_up() {
    return golos_s_up;
}

public void setGolos_s_up(int golos_s_up) {
    this.golos_s_up = golos_s_up;
}

public int getGolos_s_pp() {
    return golos_s_pp;
}

public void setGolos_s_pp(int golos_s_pp) {
    this.golos_s_pp = golos_s_pp;
}

public int getGolos_s_normal() {
    return golos_s_normal;
}

public void setGolos_s_normal(int golos_s_normal) {
    this.golos_s_normal = golos_s_normal;
}

public String getLicenca() {
    return licenca;
}

public void setLicenca(String licenca) {
    this.licenca = licenca;
}

public boolean isGr() {
    return gr;
}

public void setGr(boolean gr) {
    this.gr = gr;
}

public boolean isTitular() {
    return titular;
}

public void setTitular(boolean titular) {
    this.titular = titular;
}

public boolean getEmCampo() {
    return emCampo;
}

public void setEmCampo(boolean emCampo) {
    this.emCampo = emCampo;
}

public Integer getExcluidoAteSegundos() {
    return excluidoAteSegundos;
}

public void setExcluidoAteSegundos(Integer excluidoAteSegundos) {
    this.excluidoAteSegundos = excluidoAteSegundos;
}

public int getTempoJogoSegundos() {
    return tempoJogoSegundos;
}

public void setTempoJogoSegundos(int tempoJogoSegundos) {
    this.tempoJogoSegundos = tempoJogoSegundos;
}



        

	// guarda-redes da ficha (so leitura: updateJogo ignora-o)
	private Boolean guarda_redes;

	public Boolean getGuarda_redes() {
		return guarda_redes;
	}

	public void setGuarda_redes(Boolean guarda_redes) {
		this.guarda_redes = guarda_redes;
	}

}
