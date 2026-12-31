package sm.core.security;

import java.util.HashMap;
import java.util.Map;

import static sm.core.helper.PermissaoHelper.*;

/**
 * Matriz de acesso por padrao de rota (desenho §4.3). Negacao por omissao: um
 * padrao sem regra e recusado. Os caminhos publicos ({@code auth.public-paths})
 * ficam fora da matriz.
 *
 * <p>gestao-perfis: uma rota nova das areas fichas, performance, presencas ou jogos tem de
 * declarar {@code permissao(...)}; {@code paraStaff()} e o teto do STAFF e nao da permissao.</p>
 *
 * <p>super-utilizadores: uma rota com dados de varios clubes ou com impacto em todo o clube
 * (epoca, equipas) declara {@code superUtilizador()}.</p>
 */
public final class RegrasAcesso {

    /** Perfis de staff autorizados. */
    public enum Staff {
        /** ADMIN, TREINADOR, UTILIZADOR ou perfil nulo; o perfil STAFF so entra com {@code paraStaff()}. */
        TODOS,
        /** So ADMIN. */
        ADMIN
    }

    /** Variavel da rota, inteira ou uma parte separada por {@code _} (indice a partir de 0). */
    public static final class Variavel {
        private final String nome;
        private final int parte;

        Variavel(String nome, int parte) {
            this.nome = nome;
            this.parte = parte;
        }

        /** @return o valor inteiro, ou {@code null} se faltar ou nao for numerico */
        public Integer valor(Map<String, String> variaveis) {
            String valor = variaveis == null ? null : variaveis.get(nome);
            if (valor == null) {
                return null;
            }
            if (parte >= 0) {
                String[] partes = valor.split("_");
                if (parte >= partes.length) {
                    return null;
                }
                valor = partes[parte];
            }
            try {
                return Integer.valueOf(valor.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    /** Regra de uma rota. */
    public static final class Regra {
        private final Staff staff;
        private final boolean atleta;
        private Variavel tenant;
        private Variavel utilizador;
        private TipoRecurso tipoRecurso;
        private Variavel recurso;
        private String fotoAtleta;
        private boolean paraStaff;
        private String permissao;
        private boolean superUtilizador;

        Regra(Staff staff, boolean atleta) {
            this.staff = staff;
            this.atleta = atleta;
        }

        Regra tenant(String nome) {
            return tenant(nome, -1);
        }

        Regra tenant(String nome, int parte) {
            this.tenant = new Variavel(nome, parte);
            return this;
        }

        Regra utilizador(String nome) {
            return utilizador(nome, -1);
        }

        Regra utilizador(String nome, int parte) {
            this.utilizador = new Variavel(nome, parte);
            return this;
        }

        Regra recurso(TipoRecurso tipo, String nome) {
            return recurso(tipo, nome, -1);
        }

        Regra recurso(TipoRecurso tipo, String nome, int parte) {
            this.tipoRecurso = tipo;
            this.recurso = new Variavel(nome, parte);
            return this;
        }

        /** ATLETA: a variavel tem de ser {@code "<jid>"} ou {@code "<jid>_avatar"}. */
        Regra fotoAtleta(String nome) {
            this.fotoAtleta = nome;
            return this;
        }

        /** Rota permitida ao perfil STAFF (lista branca: sem isto, o STAFF e negado). */
        Regra paraStaff() {
            this.paraStaff = true;
            return this;
        }

        /** Permissao configuravel exigida (PermissaoHelper), verificada depois das outras regras. */
        Regra permissao(String codigo) {
            this.permissao = codigo;
            return this;
        }

        /**
         * Rota reservada a super-utilizadores ADMIN (super-utilizadores): exige identidade e aplica
         * sempre perfil, tenant e recurso.
         */
        Regra superUtilizador() {
            this.superUtilizador = true;
            return this;
        }

        public boolean isSuperUtilizador() {
            return superUtilizador;
        }

        public String getPermissao() {
            return permissao;
        }

        public boolean isParaStaff() {
            return paraStaff;
        }

        public Staff getStaff() {
            return staff;
        }

        public boolean isAtleta() {
            return atleta;
        }

        public Variavel getTenant() {
            return tenant;
        }

        public Variavel getUtilizador() {
            return utilizador;
        }

        public TipoRecurso getTipoRecurso() {
            return tipoRecurso;
        }

        public Variavel getRecurso() {
            return recurso;
        }

        public String getFotoAtleta() {
            return fotoAtleta;
        }
    }

    private static final Map<String, Regra> REGRAS = new HashMap<>();

    private static Regra staff(String padrao) {
        return regra(padrao, Staff.TODOS, false);
    }

    private static Regra staffEAtleta(String padrao) {
        return regra(padrao, Staff.TODOS, true);
    }

    private static Regra admin(String padrao) {
        return regra(padrao, Staff.ADMIN, false);
    }

    private static Regra regra(String padrao, Staff staff, boolean atleta) {
        Regra regra = new Regra(staff, atleta);
        REGRAS.put("/sm" + padrao, regra);
        return regra;
    }

    static {
        // TorneioWS: sem tenant (torneio global; P3: nao usado)
        staff("/loadAllGames");
        staff("/saveMatch");
        staff("/resetMatch");
        staff("/getClassificacaoPorRound");

        // ClubeWS e listas globais
        staffEAtleta("/getClube/{id}").paraStaff();
        staffEAtleta("/getAllClubes").paraStaff();
        staff("/updateClube").paraStaff();
        staff("/getEscaloes");
        staff("/getAllCompeticoes").paraStaff();
        staff("/getPresenca");

        // EquipaWS
        staff("/getEquipa/{id}").recurso(TipoRecurso.EQUIPA, "id").paraStaff().permissao(VER_FICHAS);
        staff("/getEquipaLight/{id}").recurso(TipoRecurso.EQUIPA, "id").paraStaff();
        staff("/getEscalaoByEquipa/{parmEquipaId}").recurso(TipoRecurso.EQUIPA, "parmEquipaId");
        // seletor de atletas (presencas, convocatorias): lista atletas de todos os escaloes do tenant; STAFF so a partir das suas equipas
        staff("/getJogadoreDisponiveis/{id}/{all}/{tenant_id}").tenant("tenant_id").recurso(TipoRecurso.EQUIPA, "id").paraStaff();
        staff("/getAllStaffDisponivel/{tenant_id}/{idequipa}").tenant("tenant_id")
                .recurso(TipoRecurso.EQUIPA, "idequipa");
        staff("/getAllJogadores/{tenant_id}").tenant("tenant_id");
        staff("/getAllStaff/{tenant_id}").tenant("tenant_id");
        staff("/getAllEpocas/{tenant_id}").tenant("tenant_id");
        staffEAtleta("/getAllEquipasEpocaAtual/{tenant_id}").tenant("tenant_id").paraStaff();
        staffEAtleta("/getEpocaAtual/{tenant_id}").tenant("tenant_id").paraStaff();
        admin("/setEpocaAtual/{idepoca}/{tenant_id}").tenant("tenant_id").recurso(TipoRecurso.EPOCA, "idepoca")
                .superUtilizador();
        admin("/createEscalaoEpoca/{tenant_id}").tenant("tenant_id").superUtilizador();
        admin("/deleteEscalaoEpoca/{tenant_id}").tenant("tenant_id").superUtilizador();
        admin("/ordenarEquipas/{tenant_id}").tenant("tenant_id");
        staff("/addStaff/{tenant_id}/{utilizador_id}").tenant("tenant_id").utilizador("utilizador_id")
                .permissao(EDITAR_FICHAS);
        staff("/addJogador/{tenant_id}/{utilizador_id}").tenant("tenant_id").utilizador("utilizador_id")
                .permissao(EDITAR_FICHAS);
        staff("/updateStaff/{idUtilizador}").utilizador("idUtilizador").paraStaff().permissao(EDITAR_FICHAS);
        staffEAtleta("/updateJogador/{idUtilizador}").utilizador("idUtilizador").paraStaff().permissao(EDITAR_FICHAS);
        staff("/equipa/addJogadorEquipa/{idEquipa}").recurso(TipoRecurso.EQUIPA, "idEquipa");
        staff("/equipa/removeJogadorEquipa/{idEquipa}").recurso(TipoRecurso.EQUIPA, "idEquipa");
        staff("/equipa/addStaffEquipa/{idEquipa}").recurso(TipoRecurso.EQUIPA, "idEquipa");
        staff("/equipa/removeStaffEquipa/{idEquipa}").recurso(TipoRecurso.EQUIPA, "idEquipa");
        staffEAtleta("/getJogador/{id}").recurso(TipoRecurso.JOGADOR, "id").paraStaff().permissao(VER_FICHAS);
        staffEAtleta("/getFaltas/{id}").recurso(TipoRecurso.JOGADOR, "id").paraStaff().permissao(VER_FICHAS);
        staffEAtleta("/getCountPresencas/{id}").recurso(TipoRecurso.JOGADOR, "id").paraStaff()
                .permissao(VER_FICHAS);
        staffEAtleta("/getHistoricobyJogador/{idJogador}/{tenant_id}").tenant("tenant_id")
                .recurso(TipoRecurso.JOGADOR, "idJogador").paraStaff().permissao(VER_FICHAS);
        staff("/getStaff/{id}").recurso(TipoRecurso.STAFF, "id").paraStaff().permissao(VER_FICHAS);

        // FicheirosWS
        staffEAtleta("/uploadfoto/{nomeFoto}/{tenantId}").tenant("tenantId").fotoAtleta("nomeFoto")
                .permissao(EDITAR_FICHAS);
        staff("/uploadLogo/{nomeFoto}/{tenantId}").tenant("tenantId").paraStaff();

        // JogoWS
        staff("/getAllJogosByEquipa/{id}").recurso(TipoRecurso.EQUIPA, "id").paraStaff().permissao(VER_JOGOS);
        staffEAtleta("/getJogosByJogadorId/{id}").recurso(TipoRecurso.JOGADOR, "id").paraStaff()
                .permissao(VER_FICHAS);
        staffEAtleta("/getJogoById/{id}").recurso(TipoRecurso.JOGO, "id").paraStaff().permissao(VER_JOGOS);
        staff("/deleteJogo/{id}").recurso(TipoRecurso.JOGO, "id").paraStaff().permissao(EDITAR_JOGOS);
        staff("/getConvocatoriaByJogoId/{id}").recurso(TipoRecurso.JOGO, "id").paraStaff().permissao(VER_JOGOS);
        staff("/createJogo").paraStaff().permissao(EDITAR_JOGOS);
        staff("/updateJogo").paraStaff().permissao(EDITAR_JOGOS);
        staff("/atualizarJogo").paraStaff().permissao(EDITAR_JOGOS);
        staff("/salvarConvocatoria").paraStaff().permissao(EDITAR_JOGOS);

        // JogoCronometroWS
        staffEAtleta("/getConfigJogo/{idJogo}").recurso(TipoRecurso.JOGO, "idJogo").paraStaff().permissao(VER_JOGOS);
        staffEAtleta("/getTimeline/{idJogo}").recurso(TipoRecurso.JOGO, "idJogo").paraStaff().permissao(VER_JOGOS);
        staffEAtleta("/getTemposJogo/{idJogo}").recurso(TipoRecurso.JOGO, "idJogo").paraStaff().permissao(VER_JOGOS);
        staff("/getEventosControle/{idJogo}").recurso(TipoRecurso.JOGO, "idJogo").paraStaff().permissao(VER_JOGOS);
        staff("/eliminarEvento/{id}").recurso(TipoRecurso.EVENTO, "id").paraStaff().permissao(EDITAR_JOGOS);
        staff("/guardarConfigJogo").paraStaff().permissao(EDITAR_JOGOS);
        staff("/registarEvento").paraStaff().permissao(EDITAR_JOGOS);
        staff("/marcarSubstituicao").paraStaff().permissao(EDITAR_JOGOS);
        staff("/editarEvento").paraStaff().permissao(EDITAR_JOGOS);
        staff("/atualizarTempoAtual").paraStaff().permissao(EDITAR_JOGOS);

        // PerformanceWS (sem identidade, o controller mantem a regra ADMIN/TREINADOR; D-C: o GET config
        // nao tem permissao na regra, o controller devolve as flags a false sem VER_PERFORMANCE)
        staff("/performance/equipa/{idEquipa}/{idUtilizador}/{tenantId}").utilizador("idUtilizador")
                .tenant("tenantId").recurso(TipoRecurso.EQUIPA, "idEquipa").paraStaff().permissao(VER_PERFORMANCE);
        staff("/performance/config/{idEquipa}/{idUtilizador}/{tenantId}").utilizador("idUtilizador")
                .tenant("tenantId").recurso(TipoRecurso.EQUIPA, "idEquipa").paraStaff();
        staff("/performance/jogador/{idJogador}/{idUtilizador}/{tenantId}").utilizador("idUtilizador")
                .tenant("tenantId").recurso(TipoRecurso.JOGADOR, "idJogador").paraStaff().permissao(VER_PERFORMANCE);
        staff("/performance/config/{idUtilizador}/{tenantId}").utilizador("idUtilizador").tenant("tenantId")
                .permissao(VER_PERFORMANCE);

        // PresencaWS
        staff("/presenca/{parmTenantId}").tenant("parmTenantId").paraStaff().permissao(GERIR_PRESENCAS);
        staff("/updatepresenca/{idUtilizador}").utilizador("idUtilizador").paraStaff().permissao(GERIR_PRESENCAS);
        // datas = ini_fim_equipa
        staff("/getPresencaByDatas/{datas}").recurso(TipoRecurso.EQUIPA, "datas", 2).paraStaff()
                .permissao(GERIR_PRESENCAS);
        // datas = equipa_data_hora
        staff("/isPresencabyEquipaDataHora/{datas}").recurso(TipoRecurso.EQUIPA, "datas", 0).paraStaff()
                .permissao(GERIR_PRESENCAS);
        staff("/getPresencaById/{id}").recurso(TipoRecurso.PRESENCA, "id").paraStaff().permissao(GERIR_PRESENCAS);
        staff("/getHistoricoById/{id}").recurso(TipoRecurso.PRESENCA, "id").paraStaff().permissao(GERIR_PRESENCAS);
        // parms = idPresenca_idUtilizador_tenantId
        admin("/eliminarPresenca/{parms}").utilizador("parms", 1).tenant("parms", 2)
                .recurso(TipoRecurso.PRESENCA, "parms", 0);
        staff("/dashboard/getTotalTrainings/{parmEquipaID}").recurso(TipoRecurso.EQUIPA, "parmEquipaID")
                .permissao(GERIR_PRESENCAS);
        staff("/dashboard/getAverageAthletes/{parmEquipaID}").recurso(TipoRecurso.EQUIPA, "parmEquipaID")
                .permissao(GERIR_PRESENCAS);
        staff("/dashboard/getAbsencePercentage/{parmEquipaID}").recurso(TipoRecurso.EQUIPA, "parmEquipaID")
                .permissao(GERIR_PRESENCAS);
        // dashboard-treinos (E1): STAFF so nas equipas da conta (recurso); identidade, tenant e equipa tambem no controller
        staff("/dashboard/resumoTreinos/{tenantId}/{idEquipa}/{periodo}").tenant("tenantId")
                .recurso(TipoRecurso.EQUIPA, "idEquipa").paraStaff().permissao(GERIR_PRESENCAS);
        // presencas-outros-escaloes: identidade, tenant e equipa tambem no controller
        staff("/getPresencasOutrosEscaloes/{tenantId}/{idEquipa}/{dataInicio}/{dataFim}").tenant("tenantId")
                .recurso(TipoRecurso.EQUIPA, "idEquipa").paraStaff().permissao(GERIR_PRESENCAS);

        // LoginWS (gestao de contas: so ADMIN)
        admin("/getAllUser/{parmTenantId}").tenant("parmTenantId");
        admin("/getAllUserWait/{parmTenantId}").tenant("parmTenantId");
        admin("/getUserByUserName/{parmUserName}/{parmTenantId}").tenant("parmTenantId");
        admin("/createUtilizador/{parmTenantId}").tenant("parmTenantId");
        admin("/reenviarEmailAtivacao/{parmTenantId}").tenant("parmTenantId");
        admin("/convidarAtleta/{parmTenantId}").tenant("parmTenantId");
        admin("/convidarStaff/{parmTenantId}").tenant("parmTenantId");
        admin("/getUser/{parmUserId}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/updateUser/{parmUserId}").recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/updateUserWithEscaloes/{parmUserId}").recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/enableUser/{parmUserId}").recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/disableUser/{parmUserId}").recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/resetPWD/{parmUserId}").recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/getEscaloesByUser/{parmUserId}").recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/getAcessoAtleta/{idJogador}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        admin("/getAcessoAtletas/{parmTenantId}").tenant("parmTenantId");
        admin("/getAcessoStaff/{idStaff}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.STAFF, "idStaff");
        admin("/getAcessoStaffs/{parmTenantId}").tenant("parmTenantId");
        admin("/getFichasStaffAssociaveis/{parmTenantId}").tenant("parmTenantId");
        admin("/previewAssociarContaStaff/{idStaff}/{idUtilizador}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.STAFF, "idStaff");
        admin("/associarContaStaff/{idStaff}/{idUtilizador}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.STAFF, "idStaff");
        admin("/desassociarContaStaff/{idUtilizador}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.UTILIZADOR, "idUtilizador");
        // atletas-ativar-unificar: o idSecundario e verificado no helper (SQL com tenant_id)
        admin("/getAtletasAdmin/{parmTenantId}").tenant("parmTenantId");
        admin("/previewDesativarJogador/{idJogador}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        admin("/desativarJogador/{idJogador}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        admin("/reativarJogador/{idJogador}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        admin("/previewUnificarJogadores/{idPrincipal}/{idSecundario}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.JOGADOR, "idPrincipal");
        admin("/unificarJogadores/{idPrincipal}/{idSecundario}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.JOGADOR, "idPrincipal");
        admin("/cancelarConvite/{parmTenantId}").tenant("parmTenantId");
        admin("/reenviarConvite/{parmTenantId}").tenant("parmTenantId");
        admin("/getcode/{parmCode}");
        admin("/gethistoricoLogins").superUtilizador();

        // PasskeyWS (as entradaPasskey* sao publicas; o controller exige sempre identidade, tenant e, nas de ADMIN,
        // o perfil e a conta do tenant)
        staffEAtleta("/registoPasskeyDesafio/{tenantId}").tenant("tenantId").paraStaff();
        staffEAtleta("/registoPasskeyVerificar/{tenantId}").tenant("tenantId").paraStaff();
        staffEAtleta("/getMinhasPasskeys/{tenantId}").tenant("tenantId").paraStaff();
        staffEAtleta("/removeMinhaPasskey/{tenantId}/{idPasskey}").tenant("tenantId").paraStaff();
        admin("/getPasskeysUtilizador/{parmUserId}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/removePasskeyUtilizador/{parmUserId}/{idPasskey}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.UTILIZADOR, "parmUserId");
        admin("/removeTodasPasskeysUtilizador/{parmUserId}/{parmTenantId}").tenant("parmTenantId")
                .recurso(TipoRecurso.UTILIZADOR, "parmUserId");

        // FuncionalidadeWS (o controller exige sempre identidade, tenant e, nas de ADMIN, o perfil)
        staffEAtleta("/getFuncionalidades/{tenantId}").tenant("tenantId").paraStaff();
        admin("/getFuncionalidadesAdmin/{tenantId}").tenant("tenantId");
        admin("/setFuncionalidade/{tenantId}").tenant("tenantId");

        // PermissaoWS (o controller exige sempre identidade, tenant e, nas de ADMIN, o perfil)
        staffEAtleta("/getPermissoes/{tenantId}").tenant("tenantId").paraStaff();
        admin("/getPermissoesAdmin/{tenantId}").tenant("tenantId");
        admin("/setPermissoesPerfil/{tenantId}").tenant("tenantId");
        admin("/reporPermissoesPerfil/{tenantId}").tenant("tenantId");

        // MicroCicloWS (o controller exige sempre a funcionalidade, o perfil e as equipas do treinador)
        staff("/getMicroCiclo/{tenantId}/{data}").tenant("tenantId").paraStaff();
        admin("/createMicroCiclo/{tenantId}").tenant("tenantId");
        admin("/submeterMicroCiclo/{tenantId}/{idMicroCiclo}").tenant("tenantId") // v9
                .recurso(TipoRecurso.MICRO_CICLO, "idMicroCiclo");
        admin("/publicarMicroCiclo/{tenantId}/{idMicroCiclo}").tenant("tenantId")
                .recurso(TipoRecurso.MICRO_CICLO, "idMicroCiclo");
        admin("/cancelarMicroCiclo/{tenantId}/{idMicroCiclo}").tenant("tenantId")
                .recurso(TipoRecurso.MICRO_CICLO, "idMicroCiclo");
        admin("/eliminarMicroCiclo/{tenantId}/{idMicroCiclo}").tenant("tenantId")
                .recurso(TipoRecurso.MICRO_CICLO, "idMicroCiclo");
        admin("/gravarTreino/{tenantId}").tenant("tenantId");
        admin("/eliminarTreino/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino");
        staff("/getTreino/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino").paraStaff();
        staff("/mudarEstadoTreino/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino");
        staff("/ajustarConvocatoria/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino");
        // treinador-ve-rascunho (T1): sem paraStaff (o STAFF e recusado aqui); perfil e equipa no helper
        staff("/gravarFisicosTreino/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino");
        // v5 (o controller/helper aplicam sempre o perfil e as equipas)
        staff("/aprovarLote/{tenantId}/{idMicroCiclo}").tenant("tenantId")
                .recurso(TipoRecurso.MICRO_CICLO, "idMicroCiclo");
        admin("/gravarGrupoEvento/{tenantId}").tenant("tenantId");
        staffEAtleta("/getMicroCicloAtleta/{tenantId}/{idJogador}/{data}").tenant("tenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        staff("/getPendentesMeus/{tenantId}").tenant("tenantId");
        // v7 (as equipas pedidas sao verificadas no helper)
        staff("/getMeusAtletas/{tenantId}/{data}").tenant("tenantId");
        // v4
        admin("/reativarMicroCiclo/{tenantId}/{idMicroCiclo}").tenant("tenantId")
                .recurso(TipoRecurso.MICRO_CICLO, "idMicroCiclo");
        admin("/copiarTreino/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino");
        staffEAtleta("/getJogosAtleta/{tenantId}/{idJogador}/{data}").tenant("tenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        // equipa do corpo: pertenca verificada no helper (sempre)
        admin("/setCorEquipa/{tenantId}").tenant("tenantId");
        staff("/getTreinosEquipaDia/{tenantId}/{idEquipa}/{data}").tenant("tenantId")
                .recurso(TipoRecurso.EQUIPA, "idEquipa").paraStaff();
        // dashboard-treinos (E2): sem permissao (so a funcionalidade, no controller); STAFF so nas equipas da conta
        staff("/getProximosTreinos/{tenantId}/{idEquipa}").tenant("tenantId").recurso(TipoRecurso.EQUIPA, "idEquipa")
                .paraStaff();
        staff("/getPresencaTreino/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino").paraStaff()
                .permissao(GERIR_PRESENCAS);
        staff("/marcarPresencaTreino/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino").paraStaff()
                .permissao(GERIR_PRESENCAS);
        staff("/ligarPresencaTreino/{tenantId}/{idTreino}/{idPresenca}").tenant("tenantId")
                .recurso(TipoRecurso.TREINO, "idTreino").paraStaff().permissao(GERIR_PRESENCAS);
        staffEAtleta("/getTreinosAtleta/{tenantId}/{idJogador}/{data}").tenant("tenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        staffEAtleta("/indicarAusencia/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino");
        // v8 (so ATLETA: o staff recebe 403 no helper)
        staffEAtleta("/responderTreino/{tenantId}/{idTreino}").tenant("tenantId").recurso(TipoRecurso.TREINO, "idTreino");
        staffEAtleta("/confirmarTodos/{tenantId}/{idJogador}").tenant("tenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        staffEAtleta("/getPorConfirmarAtleta/{tenantId}/{idJogador}").tenant("tenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        // Indisponibilidades (so ATLETA, o proprio jogador: o staff recebe 403 no helper)
        staffEAtleta("/getIndisponibilidades/{tenantId}/{idJogador}").tenant("tenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        staffEAtleta("/gravarIndisponibilidade/{tenantId}/{idJogador}").tenant("tenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");
        staffEAtleta("/cancelarIndisponibilidade/{tenantId}/{idJogador}/{idIndisponibilidade}").tenant("tenantId")
                .recurso(TipoRecurso.JOGADOR, "idJogador");

        // BalnearioWS (o controller exige MICRO_CICLO e ADMIN; o helper valida treinos, jogos e balnearios do tenant)
        admin("/getConfigBalnearios/{tenantId}").tenant("tenantId");
        admin("/gravarBalneario/{tenantId}").tenant("tenantId");
        admin("/apagarBalneario/{tenantId}/{idBalneario}").tenant("tenantId");
        admin("/gravarRegrasBalnearios/{tenantId}").tenant("tenantId");
        admin("/gravarBalnearios/{tenantId}").tenant("tenantId");
        admin("/calcularBalnearios/{tenantId}/{idMicroCiclo}").tenant("tenantId")
                .recurso(TipoRecurso.MICRO_CICLO, "idMicroCiclo");
        admin("/gravarCalculoBalnearios/{tenantId}/{idMicroCiclo}").tenant("tenantId")
                .recurso(TipoRecurso.MICRO_CICLO, "idMicroCiclo");

        // ImportacaoWS (o controller exige sempre ADMIN e o tenant do token; so super-utilizadores)
        admin("/validarImportacao/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/gravarImportacao/{tenantId}").tenant("tenantId").superUtilizador();

        // WhatsappWS (o controller exige sempre ADMIN, o tenant do token e super-utilizador)
        admin("/getWhatsappConfig/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/setWhatsappAtivo/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/getWhatsappDestinatarios/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/addWhatsappDestinatario/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/removeWhatsappDestinatario/{tenantId}/{idDestinatario}").tenant("tenantId").superUtilizador();
        admin("/enviarWhatsappTeste/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/getWhatsappEnvios/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/setWhatsappContactos/{tenantId}/{idDestinatario}").tenant("tenantId").superUtilizador();
        admin("/getWhatsappMembrosEquipa/{tenantId}/{idDestinatario}").tenant("tenantId").superUtilizador();
        admin("/setWhatsappTelemovel/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/setWhatsappContactosMembro/{tenantId}/{idDestinatario}/{idJogador}").tenant("tenantId").superUtilizador();
        admin("/removeWhatsappContactosMembro/{tenantId}/{idDestinatario}/{idJogador}").tenant("tenantId").superUtilizador();

        // WahaWS (o controller exige sempre ADMIN, o tenant do token e super-utilizador); /sm/wahaWebhook e publica
        admin("/getWahaEstado/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/addWahaSessao/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/getWahaEmparelhamento/{tenantId}/{idSessao}").tenant("tenantId").superUtilizador();
        admin("/pedirWahaCodigo/{tenantId}/{idSessao}").tenant("tenantId").superUtilizador();
        admin("/acaoWahaSessao/{tenantId}/{idSessao}/{acao}").tenant("tenantId").superUtilizador();
        admin("/enviarWahaTeste/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/getWahaTestes/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/getWahaNotificacoes/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/setWahaTipo/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/setWahaConfig/{tenantId}").tenant("tenantId").superUtilizador();
        admin("/getWahaEnvios/{tenantId}/{tipo}").tenant("tenantId").superUtilizador();
        admin("/reenviarWahaEnvios/{tenantId}").tenant("tenantId").superUtilizador();

        // NotificacaoWS (so as do proprio utilizador; v5: tambem o ATLETA, so as de convocatoria)
        staffEAtleta("/getNotificacoesNaoLidas/{tenantId}").tenant("tenantId").paraStaff();
        staffEAtleta("/getNotificacoes/{tenantId}").tenant("tenantId").paraStaff();
        staffEAtleta("/marcarNotificacaoLida/{tenantId}/{idNotificacao}").tenant("tenantId").paraStaff();
        staffEAtleta("/marcarNotificacoesLidas/{tenantId}").tenant("tenantId").paraStaff();
    }

    private RegrasAcesso() {
    }

    /** @return a regra do padrao, ou {@code null} (rota sem regra: negada) */
    public static Regra get(String padrao) {
        return padrao == null ? null : REGRAS.get(padrao.replace("//", "/"));
    }
}
