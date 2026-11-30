package sm.core.helper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.text.Collator;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import sm.core.data.DashboardTreinosData;
import sm.core.data.DashboardTreinosData.Alerta;
import sm.core.data.DashboardTreinosData.Ponto;
import sm.core.data.DashboardTreinosData.Sessao;
import sm.core.security.Identidade;

/**
 * Resumo de treinos do dashboard (dashboard-treinos, desenho §5.3): assiduidade, regularidade
 * e atletas em alerta de uma equipa. Nenhuma query le {@code motivo}; os logs nao levam nomes,
 * categorias nem motivos.
 */
@Component
public class DashboardHelper {

	private static final Logger log = LoggerFactory.getLogger(DashboardHelper.class);

	// Limiares (Q5), num so sitio
	static final int FALTAS_SEGUIDAS = 3;
	static final double ASSIDUIDADE_MINIMA = 70.0;
	static final int MINIMO_REGISTOS = 4;
	static final int FALTAS_SEM_AVISO = 2;
	static final int LIMITE_SESSOES = 10;

	// Estados de presenca_jogador (marcar_presenca.component.html)
	static final String PRESENTE = "Presente";
	static final String AVISOU = "Ausente (Avisou)";
	static final String NAO_AVISOU = "Ausente (Não Avisou)";
	static final String LESAO = "Lesão";

	public static final String SEMANAS4 = "SEMANAS4";
	public static final String MESES3 = "MESES3";
	public static final String EPOCA = "EPOCA";
	public static final Set<String> PERIODOS = Set.of(SEMANAS4, MESES3, EPOCA);

	private final DBUtils dbUtils;

	@Autowired
	private FuncionalidadeHelper funcionalidadeHelper;

	public DashboardHelper(DBUtils dbUtils) {
		this.dbUtils = dbUtils;
	}

	/** Sessao (linha de presencas) com as contagens por estado. */
	static final class Linha {
		int id;
		int data;
		String hora;
		int p;
		int fa;
		int fna;
		int l;

		Linha(int id, int data, String hora, int p, int fa, int fna, int l) {
			this.id = id;
			this.data = data;
			this.hora = hora;
			this.p = p;
			this.fa = fa;
			this.fna = fna;
			this.l = l;
		}
	}

	/** Registo de um atleta (sem motivo). */
	static final class Registo {
		int idJogador;
		String nome;
		int data;
		String estado;

		Registo(int idJogador, String nome, int data, String estado) {
			this.idJogador = idJogador;
			this.nome = nome;
			this.data = data;
			this.estado = estado;
		}
	}

	/** Indisponibilidade ATIVA hoje; categoria ja em texto, ou null se nao a pode ver. */
	static final class Indisp {
		int idJogador;
		String nome;
		int dataFim;
		String categoria;

		Indisp(int idJogador, String nome, int dataFim, String categoria) {
			this.idJogador = idJogador;
			this.nome = nome;
			this.dataFim = dataFim;
			this.categoria = categoria;
		}
	}

	public DashboardTreinosData resumoTreinos(Identidade parmIdentidade, int parmIdEquipa, String parmPeriodo) {
		int tenant = parmIdentidade.getTenantId();
		int hoje = MicroCicloHelper.hoje();
		boolean microCiclo = funcionalidadeHelper.isAtiva(tenant, FuncionalidadeHelper.MICRO_CICLO);
		try (Connection conn = dbUtils.getConnection()) {
			Integer inicioEpoca = EPOCA.equals(parmPeriodo) ? inicioEpoca(conn, parmIdEquipa, limiteEpoca(hoje)) : null;
			int inicio = inicioPeriodo(parmPeriodo, hoje, inicioEpoca);
			int desde = MicroCicloHelper.somaDias(inicio, -7 * semanasAnterior(parmPeriodo));

			List<Linha> linhas = new ArrayList<>();
			try (PreparedStatement ps = conn.prepareStatement("select p.id, p.`data`, p.hora, "
					+ "sum(pj.estado = ?) as p, sum(pj.estado = ?) as fa, sum(pj.estado = ?) as fna, sum(pj.estado = ?) as l "
					+ "from presencas p left join presenca_jogador pj on pj.id_presenca = p.id and pj.estado in (?, ?, ?, ?) "
					+ "where p.id_equipa = ? and p.`data` between ? and ? group by p.id, p.`data`, p.hora")) {
				int i = estados(ps, estados(ps, 1));
				ps.setInt(i++, parmIdEquipa);
				ps.setInt(i++, desde);
				ps.setInt(i, hoje);
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						linhas.add(new Linha(rs.getInt("id"), rs.getInt("data"), rs.getString("hora"), rs.getInt("p"),
								rs.getInt("fa"), rs.getInt("fna"), rs.getInt("l")));
					}
				}
			}
			DashboardTreinosData resultado = calcula(parmPeriodo, hoje, inicio, linhas);

			List<Registo> registos = new ArrayList<>();
			try (PreparedStatement ps = conn.prepareStatement("select pj.id_jogador, j.nome, p.`data`, pj.estado "
					+ "from presenca_jogador pj inner join presencas p on p.id = pj.id_presenca "
					+ "inner join jogador j on j.id = pj.id_jogador and j.estado = '1' "
					+ "where p.id_equipa = ? and p.`data` <= ? and pj.estado in (?, ?, ?, ?) "
					+ "and pj.id_jogador in (select eej.id_jogador from escalao_epoca_jogador eej where eej.id_escalao_epoca = ?) "
					+ "order by pj.id_jogador, p.`data` desc, p.hora desc, p.id desc")) {
				ps.setInt(1, parmIdEquipa);
				ps.setInt(2, hoje);
				int i = estados(ps, 3);
				ps.setInt(i, parmIdEquipa);
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						registos.add(new Registo(rs.getInt("id_jogador"), rs.getString("nome"), rs.getInt("data"),
								rs.getString("estado")));
					}
				}
			}

			List<Indisp> indisponiveis = microCiclo ? indisponiveis(conn, parmIdentidade, parmIdEquipa, hoje)
					: Collections.emptyList();
			resultado.setAlertas(alertas(registos, inicio, hoje, indisponiveis));
			log.info("DashboardHelper | resumoTreinos | idEquipa:{} periodo:{} inicio:{} sessoes:{} alertas:{}", parmIdEquipa,
					parmPeriodo, inicio, resultado.getSessoes(), resultado.getAlertas().size());
			return resultado;
		} catch (SQLException e) {
			log.error("DashboardHelper | resumoTreinos | Erro: " + e.getMessage(), e);
			throw new IllegalStateException("Erro de base de dados.", e);
		}
	}

	/** Os 4 estados a partir do indice dado; devolve o indice seguinte. */
	private static int estados(PreparedStatement ps, int parmIndice) throws SQLException {
		ps.setString(parmIndice, PRESENTE);
		ps.setString(parmIndice + 1, AVISOU);
		ps.setString(parmIndice + 2, NAO_AVISOU);
		ps.setString(parmIndice + 3, LESAO);
		return parmIndice + 4;
	}

	/** Q4: primeiro treino ou jogo da equipa (yyyymmdd), ou null sem nenhum. */
	private static Integer inicioEpoca(Connection conn, int parmIdEquipa, int parmLimite) throws SQLException {
		Integer inicio = null;
		try (PreparedStatement ps = conn
				.prepareStatement("select min(`data`) from presencas where id_equipa = ? and `data` >= ?")) {
			ps.setInt(1, parmIdEquipa);
			ps.setInt(2, parmLimite);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next() && rs.getObject(1) != null) {
					inicio = rs.getInt(1);
				}
			}
		}
		try (PreparedStatement ps = conn.prepareStatement("select min(`data`) from jogo where equipa_id = ? and `data` >= ?")) {
			ps.setInt(1, parmIdEquipa);
			ps.setDate(2, java.sql.Date.valueOf(MicroCicloHelper.paraData(parmLimite)));
			try (ResultSet rs = ps.executeQuery()) {
				java.sql.Date data = rs.next() ? rs.getDate(1) : null;
				if (data != null) {
					int jogo = MicroCicloHelper.paraInt(data.toLocalDate());
					inicio = inicio == null ? jogo : Math.min(inicio, jogo);
				}
			}
		}
		return inicio;
	}

	/** D4 (IND-R36): categoria so para quem a pode ver; motivo nunca lido. */
	private static List<Indisp> indisponiveis(Connection conn, Identidade parmIdentidade, int parmIdEquipa, int parmHoje)
			throws SQLException {
		int tenant = parmIdentidade.getTenantId();
		List<Object[]> linhas = new ArrayList<>();
		try (PreparedStatement ps = conn.prepareStatement("select i.id_jogador, j.nome, i.data_fim, i.categoria "
				+ "from indisponibilidade i inner join jogador j on j.id = i.id_jogador "
				+ "where j.tenant_id = ? and j.estado = '1' and i.estado = 'ATIVA' and i.data_inicio <= ? and i.data_fim >= ? "
				+ "and i.id_jogador in (select eej.id_jogador from escalao_epoca_jogador eej where eej.id_escalao_epoca = ?)")) {
			ps.setInt(1, tenant);
			ps.setInt(2, parmHoje);
			ps.setInt(3, parmHoje);
			ps.setInt(4, parmIdEquipa);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					linhas.add(new Object[] { rs.getInt(1), rs.getString(2), rs.getInt(3), rs.getString(4) });
				}
			}
		}
		Set<Integer> equipasConta = parmIdentidade.isTreinador()
				? MicroCicloHelper.equipasDoUtilizador(conn, parmIdentidade.getIdUtilizador())
				: Collections.emptySet();
		// ADMIN, UTILIZADOR e TREINADOR com a equipa na conta: a decisao nao depende das equipas do atleta
		boolean precisaEquipasAtleta = parmIdentidade.isTreinador() && !parmIdentidade.isAdmin()
				&& !equipasConta.contains(parmIdEquipa);
		List<Indisp> resultado = new ArrayList<>();
		for (Object[] linha : linhas) {
			int idJogador = (Integer) linha[0];
			Set<Integer> equipasAtleta = precisaEquipasAtleta ? MicroCicloHelper.equipasDoAtleta(conn, tenant, idJogador)
					: Collections.emptySet();
			boolean pode = IndisponibilidadeHelper.podeVerMotivo(parmIdentidade, equipasConta, parmIdEquipa, equipasAtleta);
			resultado.add(new Indisp(idJogador, (String) linha[1], (Integer) linha[2],
					pode ? MicroCicloHelper.categoriaTexto((String) linha[3]) : null));
		}
		return resultado;
	}

	// ==================== calculos (puros) ====================

	/** D7: inicio do periodo atual (yyyymmdd). */
	static int inicioPeriodo(String parmPeriodo, int parmHoje, Integer parmInicioEpoca) {
		int segunda = MicroCicloHelper.segundaDe(parmHoje);
		switch (parmPeriodo) {
		case SEMANAS4:
			return MicroCicloHelper.somaDias(segunda, -21);
		case MESES3:
			return MicroCicloHelper.somaDias(segunda, -84);
		default:
			return parmInicioEpoca == null ? parmHoje : Math.max(limiteEpoca(parmHoje), Math.min(parmInicioEpoca, parmHoje));
		}
	}

	// shortcut: limita a Epoca a 1 ano; trocar pelo inicio real da epoca (epoca.anoinicio) se o dono o definir
	static int limiteEpoca(int parmHoje) {
		return MicroCicloHelper.somaDias(parmHoje, -366);
	}

	/** D7: semanas do periodo anterior (0 na Epoca: sem anterior). */
	static int semanasAnterior(String parmPeriodo) {
		return SEMANAS4.equals(parmPeriodo) ? 4 : MESES3.equals(parmPeriodo) ? 13 : 0;
	}

	/** R9: semanas civis com pelo menos um dia em [inicio, fim]. */
	static int semanasEntre(int parmInicio, int parmFim) {
		long dias = ChronoUnit.DAYS.between(MicroCicloHelper.paraData(MicroCicloHelper.segundaDe(parmInicio)),
				MicroCicloHelper.paraData(MicroCicloHelper.segundaDe(parmFim)));
		return (int) (dias / 7) + 1;
	}

	static Double arredonda(double parmValor) {
		return BigDecimal.valueOf(parmValor).setScale(1, RoundingMode.HALF_UP).doubleValue();
	}

	/** % com 1 casa; null sem denominador. */
	static Double pct(int parmNum, int parmDen) {
		return parmDen == 0 ? null : arredonda(parmNum * 100.0 / parmDen);
	}

	static Double media(int parmNum, int parmDen) {
		return parmDen == 0 ? null : arredonda((double) parmNum / parmDen);
	}

	static Double diferenca(Double parmAtual, Double parmAnterior) {
		return parmAtual == null || parmAnterior == null ? null : arredonda(parmAtual - parmAnterior);
	}

	private static Ponto ponto(int parmInicio, int parmFim, List<Linha> parmAtuais) {
		int sessoes = 0, p = 0, f = 0;
		for (Linha l : parmAtuais) {
			if (l.data >= parmInicio && l.data <= parmFim) {
				sessoes++;
				p += l.p;
				f += l.fa + l.fna;
			}
		}
		Ponto ponto = new Ponto();
		ponto.setInicio(parmInicio);
		ponto.setFim(parmFim);
		ponto.setSessoes(sessoes);
		ponto.setAssiduidade(pct(p, p + f));
		return ponto;
	}

	/** R6-R14 sobre as sessoes de [inicio do anterior, hoje]; sem os alertas. */
	static DashboardTreinosData calcula(String parmPeriodo, int parmHoje, int parmInicio, List<Linha> parmLinhas) {
		int n = semanasAnterior(parmPeriodo);
		int inicioAnterior = MicroCicloHelper.somaDias(parmInicio, -7 * n);
		int sessoes = 0, p = 0, fa = 0, fna = 0, l = 0;
		int sessoesAnt = 0, pAnt = 0, fAnt = 0;
		List<Linha> atuais = new ArrayList<>();
		Map<Integer, Integer> porSemana = new HashMap<>();
		for (Linha linha : parmLinhas) {
			if (linha.data >= parmInicio && linha.data <= parmHoje) {
				sessoes++;
				p += linha.p;
				fa += linha.fa;
				fna += linha.fna;
				l += linha.l;
				atuais.add(linha);
				porSemana.merge(MicroCicloHelper.segundaDe(linha.data), 1, Integer::sum);
			} else if (n > 0 && linha.data >= inicioAnterior && linha.data < parmInicio) {
				sessoesAnt++;
				pAnt += linha.p;
				fAnt += linha.fa + linha.fna;
			}
		}
		DashboardTreinosData r = new DashboardTreinosData();
		r.setPeriodo(parmPeriodo);
		r.setHoje(parmHoje);
		r.setDataInicio(parmInicio);
		r.setDataFim(parmHoje);
		r.setGranularidade(EPOCA.equals(parmPeriodo) ? "MES" : "SEMANA");
		r.setSessoes(sessoes);
		r.setPresentes(p);
		r.setAvisou(fa);
		r.setNaoAvisou(fna);
		r.setLesao(l);
		r.setAssiduidade(pct(p, p + fa + fna));
		boolean comAnterior = n > 0 && sessoesAnt > 0;
		r.setVariacaoAssiduidade(comAnterior ? diferenca(r.getAssiduidade(), pct(pAnt, pAnt + fAnt)) : null);
		r.setMediaAtletas(media(p, sessoes));
		r.setFaltasSemAviso(pct(fna, p + fa + fna));
		int semanas = semanasEntre(parmInicio, parmHoje);
		r.setSemanas(semanas);
		r.setTreinosPorSemana(media(sessoes, semanas));
		r.setVariacaoTreinosPorSemana(comAnterior ? diferenca(r.getTreinosPorSemana(), media(sessoesAnt, n)) : null);

		List<Ponto> tendencia = new ArrayList<>();
		int semSemana = 0;
		int segundaHoje = MicroCicloHelper.segundaDe(parmHoje);
		for (int seg = MicroCicloHelper.segundaDe(parmInicio); seg <= segundaHoje; seg = MicroCicloHelper.somaDias(seg, 7)) {
			int domingo = MicroCicloHelper.somaDias(seg, 6);
			if (domingo < parmHoje && !porSemana.containsKey(seg)) {
				semSemana++; // D8: so semanas ja terminadas
			}
			if (!EPOCA.equals(parmPeriodo)) {
				tendencia.add(ponto(Math.max(seg, parmInicio), Math.min(domingo, parmHoje), atuais));
			}
		}
		if (EPOCA.equals(parmPeriodo)) {
			YearMonth fim = YearMonth.from(MicroCicloHelper.paraData(parmHoje));
			for (YearMonth mes = YearMonth.from(MicroCicloHelper.paraData(parmInicio)); !mes.isAfter(fim); mes = mes
					.plusMonths(1)) {
				tendencia.add(ponto(Math.max(MicroCicloHelper.paraInt(mes.atDay(1)), parmInicio),
						Math.min(MicroCicloHelper.paraInt(mes.atEndOfMonth()), parmHoje), atuais));
			}
		}
		r.setSemanasSemTreino(semSemana);
		r.setTendencia(tendencia);

		atuais.sort(Comparator.comparingInt((Linha x) -> x.data)
				.thenComparing(x -> x.hora, Comparator.nullsFirst(Comparator.<String>naturalOrder()))
				.thenComparingInt(x -> x.id).reversed());
		List<Sessao> ultimas = new ArrayList<>();
		for (Linha linha : atuais.subList(0, Math.min(LIMITE_SESSOES, atuais.size()))) {
			Sessao s = new Sessao();
			s.setId(linha.id);
			s.setData(linha.data);
			s.setHora(linha.hora);
			s.setPresentes(linha.p);
			s.setRegistos(linha.p + linha.fa + linha.fna + linha.l);
			s.setAssiduidade(pct(linha.p, linha.p + linha.fa + linha.fna));
			ultimas.add(s);
		}
		r.setUltimasSessoes(ultimas);
		return r;
	}

	private static boolean e(String parmEstado, String parmConstante) {
		// o "in" do SQL compara sem maiusculas (collation ci); aqui igual
		return parmEstado != null && parmEstado.trim().equalsIgnoreCase(parmConstante);
	}

	/** Regras ativas pela ordem de R18 (faltas seguidas, sem aviso, assiduidade baixa, lesao, indisponivel). */
	private static boolean[] regras(Alerta a) {
		return new boolean[] { a.getFaltasSeguidas() > 0, a.getFaltasSemAviso() > 0, a.getAssiduidade() != null,
				a.getLesaoDesde() != null, a.getIndisponivelAte() != null };
	}

	private static int numeroRegras(Alerta a) {
		int n = 0;
		for (boolean regra : regras(a)) {
			n += regra ? 1 : 0;
		}
		return n;
	}

	private static int primeiraRegra(Alerta a) {
		boolean[] regras = regras(a);
		for (int i = 0; i < regras.length; i++) {
			if (regras[i]) {
				return i;
			}
		}
		return regras.length;
	}

	/**
	 * R17-R18. {@code parmRegistos} vem por atleta e do mais recente para o mais antigo (todas as
	 * datas ate hoje); o periodo atual e [inicio, hoje].
	 */
	static List<Alerta> alertas(List<Registo> parmRegistos, int parmInicio, int parmHoje, List<Indisp> parmIndisp) {
		Map<Integer, Alerta> mapa = new LinkedHashMap<>();
		Map<Integer, int[]> contagens = new HashMap<>(); // seguidas, sequencia fechada, P, FA, FNA
		for (Registo reg : parmRegistos) {
			Alerta a = mapa.get(reg.idJogador);
			int[] c = contagens.get(reg.idJogador);
			if (a == null) {
				a = new Alerta();
				a.setIdJogador(reg.idJogador);
				a.setNome(reg.nome);
				mapa.put(reg.idJogador, a);
				c = new int[5];
				contagens.put(reg.idJogador, c);
				if (e(reg.estado, LESAO)) {
					a.setLesaoDesde(reg.data); // o ultimo registo e Lesao
				}
			}
			boolean falta = e(reg.estado, AVISOU) || e(reg.estado, NAO_AVISOU);
			if (c[1] == 0) {
				if (falta) {
					c[0]++;
				} else if (e(reg.estado, PRESENTE)) {
					c[1] = 1; // a Lesao nao conta nem interrompe
				}
			}
			if (reg.data >= parmInicio && reg.data <= parmHoje) {
				if (e(reg.estado, PRESENTE)) {
					c[2]++;
				} else if (e(reg.estado, AVISOU)) {
					c[3]++;
				} else if (e(reg.estado, NAO_AVISOU)) {
					c[4]++;
				}
			}
		}
		for (Map.Entry<Integer, Alerta> entrada : mapa.entrySet()) {
			Alerta a = entrada.getValue();
			int[] c = contagens.get(entrada.getKey());
			int registos = c[2] + c[3] + c[4];
			a.setFaltasSeguidas(c[0] >= FALTAS_SEGUIDAS ? c[0] : 0);
			a.setFaltasSemAviso(c[4] >= FALTAS_SEM_AVISO ? c[4] : 0);
			a.setRegistosPeriodo(registos);
			if (registos >= MINIMO_REGISTOS && c[2] * 100.0 / registos < ASSIDUIDADE_MINIMA) {
				a.setAssiduidade(pct(c[2], registos));
			}
		}
		for (Indisp i : parmIndisp) {
			Alerta a = mapa.get(i.idJogador);
			if (a == null) {
				a = new Alerta();
				a.setIdJogador(i.idJogador);
				a.setNome(i.nome);
				mapa.put(i.idJogador, a);
			}
			a.setIndisponivelAte(i.dataFim);
			a.setCategoria(i.categoria);
		}
		Collator collator = Collator.getInstance(Locale.forLanguageTag("pt-PT"));
		List<Alerta> lista = new ArrayList<>();
		for (Alerta a : mapa.values()) {
			if (numeroRegras(a) > 0) {
				lista.add(a);
			}
		}
		lista.sort(Comparator.comparingInt((Alerta a) -> -numeroRegras(a)).thenComparingInt(DashboardHelper::primeiraRegra)
				.thenComparing(a -> a.getNome() == null ? "" : a.getNome(), collator));
		return lista;
	}

	// ==================== self-check ====================

	/**
	 * Self-check dos calculos (CA3, CA4, CA5, CA8, CA9), fora do runtime e sem testes Maven nem BD.
	 * Correr com {@code java -cp target/classes;<slf4j-api.jar> sm.core.helper.DashboardHelper}.
	 */
	public static void main(String[] args) {
		int hoje = 20261129; // domingo
		int inicio = inicioPeriodo(SEMANAS4, hoje, null);
		confirma(inicio == 20261102, "SEMANAS4 comeca 2.a feira de ha 3 semanas");
		confirma(semanasEntre(inicio, hoje) == 4, "4 semanas civis");
		confirma(inicioPeriodo(MESES3, hoje, null) == 20260831 && semanasEntre(20260831, hoje) == 13, "13 semanas");
		confirma(semanasEntre(20261128, 20261128) == 1, "Epoca de um dia: 1 semana");
		confirma(inicioPeriodo(EPOCA, hoje, 19000101) == 20251128, "Epoca anterior ao limite fica no limite");
		confirma(inicioPeriodo(EPOCA, hoje, 20260901) == 20260901, "Epoca dentro do limite inalterada");

		// CA4: 10 P / 2 FA / 1 FNA / 2 L -> 76,9%, registos 15; so faltas -> 0,0; sem registos -> null
		List<Linha> ca4 = List.of(new Linha(1, 20261127, "19:00", 10, 2, 1, 2), new Linha(2, 20261126, "19:00", 0, 3, 0, 0),
				new Linha(3, 20261125, "19:00", 0, 0, 0, 0));
		DashboardTreinosData r = calcula(SEMANAS4, hoje, inicio, ca4);
		confirma(r.getUltimasSessoes().get(0).getAssiduidade() == 76.9, "CA4 76,9");
		confirma(r.getUltimasSessoes().get(0).getRegistos() == 15 && r.getLesao() == 2, "CA4 lesao a parte");
		confirma(r.getUltimasSessoes().get(1).getAssiduidade() == 0.0, "CA4 so faltas 0,0");
		confirma(r.getUltimasSessoes().get(2).getAssiduidade() == null, "CA4 sem registos");
		confirma(calcula(SEMANAS4, hoje, inicio, List.of()).getAssiduidade() == null, "CA4 periodo vazio");

		// CA5: 12, 11, 12 presentes -> 11,7
		r = calcula(SEMANAS4, hoje, inicio, List.of(new Linha(1, 20261123, "19:00", 12, 0, 0, 0),
				new Linha(2, 20261124, "19:00", 11, 0, 0, 0), new Linha(3, 20261125, "19:00", 12, 0, 0, 0)));
		confirma(r.getMediaAtletas() == 11.7, "CA5 11,7");

		// CA8: 10 sessoes em 4 semanas, a 1.a sem treinos -> 2,5 e 1 semana sem treinos
		List<Linha> ca8 = new ArrayList<>();
		int[] datas = { 20261109, 20261110, 20261111, 20261116, 20261117, 20261118, 20261119, 20261123, 20261124, 20261125 };
		for (int i = 0; i < datas.length; i++) {
			ca8.add(new Linha(i + 1, datas[i], "19:00", 10, 0, 0, 0));
		}
		r = calcula(SEMANAS4, hoje, inicio, ca8);
		confirma(r.getTreinosPorSemana() == 2.5 && r.getSemanasSemTreino() == 1, "CA8 2,5 e 1 semana");
		confirma(r.getTendencia().size() == 4 && r.getTendencia().get(0).getAssiduidade() == null, "CA6 falha sem ponto");
		confirma(r.getUltimasSessoes().size() == LIMITE_SESSOES && r.getUltimasSessoes().get(0).getId() == 10, "CA7");
		r = calcula(SEMANAS4, 20261123, inicioPeriodo(SEMANAS4, 20261123, null), ca8);
		confirma(r.getSemanasSemTreino() == 1, "D8 semana atual nao conta");

		// CA3: 80% atual, 75% anterior -> +5,0; sem anterior -> null; Epoca -> null
		List<Linha> ca3 = List.of(new Linha(1, 20261110, "19:00", 8, 2, 0, 0), new Linha(2, 20261020, "19:00", 3, 1, 0, 0));
		r = calcula(SEMANAS4, hoje, inicio, ca3);
		confirma(r.getVariacaoAssiduidade() == 5.0, "CA3 +5,0");
		confirma(calcula(SEMANAS4, hoje, inicio, ca3.subList(0, 1)).getVariacaoAssiduidade() == null, "CA3 sem anterior");
		confirma(calcula(EPOCA, hoje, 20260901, ca3).getVariacaoAssiduidade() == null, "CA3 Epoca");
		confirma("MES".equals(calcula(EPOCA, hoje, 20260901, ca3).getGranularidade())
				&& calcula(EPOCA, hoje, 20260901, ca3).getTendencia().size() == 3, "Epoca por mes");

		// CA9 (mais recente primeiro)
		List<Registo> ca9 = new ArrayList<>();
		ca9.add(new Registo(1, "Ana", 20261127, NAO_AVISOU));
		ca9.add(new Registo(1, "Ana", 20261126, AVISOU));
		ca9.add(new Registo(1, "Ana", 20261125, LESAO));
		ca9.add(new Registo(1, "Ana", 20261124, NAO_AVISOU));
		ca9.add(new Registo(2, "Bruno", 20261127, AVISOU));
		ca9.add(new Registo(2, "Bruno", 20261126, AVISOU));
		ca9.add(new Registo(2, "Bruno", 20261125, PRESENTE));
		ca9.add(new Registo(2, "Bruno", 20261124, AVISOU));
		ca9.add(new Registo(3, "Carla", 20261127, PRESENTE));
		ca9.add(new Registo(3, "Carla", 20261126, AVISOU));
		ca9.add(new Registo(3, "Carla", 20261125, AVISOU));
		ca9.add(new Registo(4, "Duarte", 20261127, LESAO));
		ca9.add(new Registo(4, "Duarte", 20261120, PRESENTE));
		List<Alerta> alertas = alertas(ca9, inicio, hoje, List.of(new Indisp(5, "Eva", 20261203, null)));
		Alerta ana = alertas.get(0);
		confirma(ana.getIdJogador() == 1 && ana.getFaltasSeguidas() == 3 && ana.getFaltasSemAviso() == 2,
				"CA9 Ana 3 seguidas e 2 sem aviso, primeira");
		Alerta bruno = alertas.stream().filter(a -> a.getIdJogador() == 2).findFirst().orElse(null);
		confirma(bruno != null && bruno.getFaltasSeguidas() == 0 && bruno.getAssiduidade() == 25.0,
				"CA9 Bruno sem faltas seguidas, assiduidade baixa");
		confirma(alertas.stream().noneMatch(a -> a.getIdJogador() == 3), "CA9 Carla com 3 registos nao entra");
		confirma(alertas.get(2).getIdJogador() == 4 && alertas.get(2).getLesaoDesde() == 20261127, "lesao depois");
		confirma(alertas.get(3).getIdJogador() == 5 && alertas.get(3).getIndisponivelAte() == 20261203, "indisponivel");
		System.out.println("DashboardHelper self-check OK");
	}

	private static void confirma(boolean parmCondicao, String parmCaso) {
		if (!parmCondicao) {
			throw new IllegalStateException("self-check falhou: " + parmCaso);
		}
	}
}
