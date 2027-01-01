package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import sm.core.data.PedidoWahaReenvioData;
import sm.core.data.PedidoWahaTipoData;
import sm.core.data.WahaConfigData;
import sm.core.data.WahaEnvioData;
import sm.core.data.WahaEscalaoData;
import sm.core.data.WahaNotificacoesData;
import sm.core.data.WahaTipoData;
import sm.core.security.ConflitoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;

/**
 * Notificacoes pela WAHA (desenho whatsapp-waha-notificacoes B4): buffer de eventos por thread entregue depois do
 * commit, canal por tipo, destinos (lista da Meta ou contas de staff), fila persistida em waha_envio, envio sequencial
 * por sessao com 3-8 s, silencio, reinicio, reenvio e as rotas T1-T5. Logs so com tenant, tipo, ids, estados e
 * contagens: nunca numeros completos, textos, modelos, chave ou segredo.
 */
@Component
public class WahaNotificacaoHelper {

	private static final Logger log = LoggerFactory.getLogger(WahaNotificacaoHelper.class);

	private static final ZoneId LISBOA = ZoneId.of("Europe/Lisbon");
	private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	public static final String WAHA = "WAHA";
	public static final String META = "META";
	public static final String NENHUM = "NENHUM";
	private static final Set<String> CANAIS = Set.of(WAHA, META, NENHUM);
	static final String PUBLICACAO = "MICRO_CICLO_PUBLICADO";

	private static final String JOGADOR = "JOGADOR";
	private static final String STAFF = "STAFF";
	private static final String UTILIZADOR = "UTILIZADOR";
	private static final String TREINADOR = "TREINADOR";
	private static final String ADMIN = "ADMIN";

	private static final String ERRO_REINICIO = "Reinício durante o envio: a mensagem pode ter sido enviada.";
	private static final String MSG_SESSAO = "Sessão inválida.";
	private static final String SILENCIO_INICIO = "22:00";
	private static final String SILENCIO_FIM = "08:00";

	/**
	 * Evento depois do commit. Tipos de atleta: porAtleta (jogador -> variaveis proprias) e, na publicacao,
	 * equipasPublicacao. Tipos de staff (D29): porTreinador (contas de destinatariosEquipa) e porAdmin (contas de
	 * destinatariosAdmin), cada conta com as suas variaveis, ja sem o autor.
	 */
	public record Evento(int tenant, String tipo, Integer idReferencia, String descricao, Integer idUtilizador,
			Map<String, String> comuns, Map<Integer, Map<String, String>> porAtleta, Set<Integer> equipasPublicacao,
			Map<Integer, Map<String, String>> porTreinador, Map<Integer, Map<String, String>> porAdmin) {
	}

	/** Configuracao de um tipo (sem linha: omissao D6). */
	private record ConfigTipo(String canal, String modelo, Integer idSessao, boolean treinadores, boolean admins) {
	}

	/** Uma linha a inserir em waha_envio. */
	private record Destino(String tipoPessoa, int idPessoa, String tipoEntrada, Integer idEntrada, String contacto,
			String nome, String atleta, String guardado, boolean inativo, Map<String, String> proprias) {
	}

	private final DBUtils dbUtils;
	private final WahaHelper wahaHelper;
	private final WhatsappHelper whatsappHelper;

	/** D16: niveis de emTransacao abertos nesta thread (o de cima recebe os eventos). */
	private final ThreadLocal<Deque<List<Evento>>> buffer = new ThreadLocal<>();

	private final ThreadPoolExecutor eventos = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
			new LinkedBlockingQueue<>(), daemon("waha-eventos"), new ThreadPoolExecutor.AbortPolicy());
	private final ScheduledExecutorService agendador = Executors.newSingleThreadScheduledExecutor(daemon("waha-agendador"));
	private final ExecutorService envio = Executors.newFixedThreadPool(10, daemon("waha-envio"));
	/** D10: sessoes com uma thread de envio a correr. */
	private final Set<Integer> emCurso = ConcurrentHashMap.newKeySet();
	private final AtomicLong ultimoErro = new AtomicLong();
	private volatile boolean recuperado;
	private volatile long ultimaLimpeza;

	public WahaNotificacaoHelper(DBUtils dbUtils, WahaHelper wahaHelper, WhatsappHelper whatsappHelper) {
		this.dbUtils = dbUtils;
		this.wahaHelper = wahaHelper;
		this.whatsappHelper = whatsappHelper;
	}

	private static java.util.concurrent.ThreadFactory daemon(String parmNome) {
		return r -> {
			Thread t = new Thread(r, parmNome);
			t.setDaemon(true);
			return t;
		};
	}

	/** O 1.o tick (logo no arranque, antes de haver pedidos) faz a recuperacao D12; nao atrasa o arranque. */
	@PostConstruct
	void arranca() {
		agendador.scheduleWithFixedDelay(this::tick, 0, 5, TimeUnit.SECONDS);
	}

	@PreDestroy
	void para() {
		agendador.shutdownNow();
		envio.shutdownNow();
		eventos.shutdownNow();
	}

	/** Mapa de variaveis a partir de pares nome/valor; null -> "". */
	public static Map<String, String> valores(String... parmPares) {
		Map<String, String> mapa = new LinkedHashMap<>();
		for (int i = 0; i + 1 < parmPares.length; i += 2) {
			mapa.put(parmPares[i], parmPares[i + 1] == null ? "" : parmPares[i + 1]);
		}
		return mapa;
	}

	// ==================== a) buffer (D16) ====================

	/** Abre um nivel (inicio de emTransacao/emSimulacao). */
	public void inicia() {
		Deque<List<Evento>> pilha = buffer.get();
		if (pilha == null) {
			pilha = new ArrayDeque<>();
			buffer.set(pilha);
		}
		pilha.push(new ArrayList<>());
	}

	/** Fecha o nivel: em ok junta ao de cima ou, no ultimo, despacha; senao descarta. Nunca lanca. */
	public void termina(boolean parmOk) {
		try {
			Deque<List<Evento>> pilha = buffer.get();
			if (pilha == null || pilha.isEmpty()) {
				buffer.remove();
				return;
			}
			List<Evento> nivel = pilha.pop();
			if (pilha.isEmpty()) {
				buffer.remove();
				if (parmOk) {
					nivel.forEach(this::despacha);
				}
			} else if (parmOk) {
				pilha.peek().addAll(nivel);
			}
		} catch (RuntimeException e) {
			buffer.remove();
			log.warn("WahaNotificacao | termina | {}", e.getClass().getSimpleName());
		}
	}

	private List<Evento> nivel(String parmTipo) {
		Deque<List<Evento>> pilha = buffer.get();
		if (pilha == null || pilha.isEmpty()) {
			log.warn("WahaNotificacao | regista | tipo:{} fora de transacao: descartado", parmTipo);
			return null;
		}
		return pilha.peek();
	}

	public void regista(Evento parmEvento) {
		List<Evento> nivel = nivel(parmEvento.tipo());
		if (nivel != null) {
			nivel.add(parmEvento);
		}
	}

	/** Tipos de atleta: junta o jogador ao evento (tipo, idReferencia) do nivel atual, ou cria-o. */
	public void regista(int parmTenant, String parmTipo, Integer parmIdRef, String parmDescricao, Integer parmIdUtilizador,
			Map<String, String> parmComuns, int parmIdJogador, Map<String, String> parmProprias) {
		List<Evento> nivel = nivel(parmTipo);
		if (nivel == null) {
			return;
		}
		for (Evento e : nivel) {
			if (e.tenant() == parmTenant && e.tipo().equals(parmTipo) && java.util.Objects.equals(e.idReferencia(), parmIdRef)
					&& e.porTreinador().isEmpty() && e.porAdmin().isEmpty()) {
				e.porAtleta().putIfAbsent(parmIdJogador, parmProprias);
				return;
			}
		}
		Map<Integer, Map<String, String>> porAtleta = new LinkedHashMap<>();
		porAtleta.put(parmIdJogador, parmProprias);
		nivel.add(new Evento(parmTenant, parmTipo, parmIdRef, parmDescricao, parmIdUtilizador, parmComuns, porAtleta, null,
				Map.of(), Map.of()));
	}

	/** Tipos de staff (D29): treinadores da equipa e ADMIN do clube (sem o autor), com as suas variaveis. */
	public void registaStaff(int parmTenant, String parmTipo, Integer parmIdRef, String parmDescricao,
			Integer parmIdUtilizador, Map<String, String> parmComuns, Map<Integer, Map<String, String>> parmPorTreinador,
			Map<Integer, Map<String, String>> parmPorAdmin) {
		regista(new Evento(parmTenant, parmTipo, parmIdRef, parmDescricao, parmIdUtilizador, parmComuns, Map.of(), null,
				parmPorTreinador, parmPorAdmin));
	}

	/** Contas sem duplicados e sem o autor, cada uma com um mapa proprio vazio. */
	public static Map<Integer, Map<String, String>> contas(Collection<Integer> parmContas, int parmAutor) {
		Map<Integer, Map<String, String>> mapa = new LinkedHashMap<>();
		for (Integer c : parmContas) {
			if (c != parmAutor) {
				mapa.put(c, Map.of());
			}
		}
		return mapa;
	}

	/** Fora de emTransacao (convocatoria de jogo): despacha ja, depois do commit de quem chama. */
	public void agenda(Evento parmEvento) {
		despacha(parmEvento);
	}

	private void despacha(Evento parmEvento) {
		try {
			eventos.execute(() -> processa(parmEvento));
		} catch (RejectedExecutionException e) {
			// so acontece com o executor parado (encerramento): o dono nao quer limites, a fila nao tem teto
			log.error("WahaNotificacao | despacha | tenant:{} tipo:{} ref:{} executor parado: descartado", parmEvento.tenant(),
					parmEvento.tipo(), parmEvento.idReferencia());
		}
	}

	// ==================== b) canal ====================

	private static String omissao(String parmTipo) {
		return PUBLICACAO.equals(parmTipo) ? META : NENHUM;
	}

	/** D6/D8: canal do tipo; sem linha ou com erro, a omissao. Nunca lanca. */
	public String canal(int parmTenant, String parmTipo) {
		try (Connection conn = dbUtils.getConnection()) {
			ConfigTipo c = configTipo(conn, parmTenant, parmTipo);
			return c.canal();
		} catch (Exception e) {
			log.warn("WahaNotificacao | canal | tenant:{} tipo:{} {}", parmTenant, parmTipo, e.getClass().getSimpleName());
			return omissao(parmTipo);
		}
	}

	private static ConfigTipo configTipo(Connection conn, int parmTenant, String parmTipo) throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement("select canal, modelo, id_sessao, staff_treinadores, "
				+ "staff_admins from waha_tipo where tenant_id = ? and tipo = ?")) {
			ps.setInt(1, parmTenant);
			ps.setString(2, parmTipo);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					return new ConfigTipo(rs.getString("canal"), rs.getString("modelo"), inteiro(rs, "id_sessao"),
							"1".equals(rs.getString("staff_treinadores")), "1".equals(rs.getString("staff_admins")));
				}
			}
		}
		return new ConfigTipo(omissao(parmTipo), null, null, true, true);
	}

	// ==================== b2) equipas dos treinadores (desenho whatsapp-waha-equipas-treinadores B4) ====================

	private static final int MAX_ESCALOES = 100;

	/** Escaloes escolhidos para os treinadores no tipo; vazio = todos. */
	private static Set<Integer> escaloesTreinadores(Connection conn, int parmTenant, String parmTipo) throws SQLException {
		Set<Integer> escolha = new HashSet<>();
		try (PreparedStatement ps = conn.prepareStatement("select x.id_escalao from waha_tipo_escalao x inner join "
				+ "waha_tipo t on t.id = x.id_tipo where t.tenant_id = ? and t.tipo = ?")) {
			ps.setInt(1, parmTenant);
			ps.setString(2, parmTipo);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					escolha.add(rs.getInt(1));
				}
			}
		}
		return escolha;
	}

	/** Das equipas (escalao_epoca.id, ja do tenant), as que os treinadores podem receber neste tipo. Lanca no erro. */
	public Set<Integer> equipasTreinadores(Connection conn, int parmTenant, String parmTipo, Collection<Integer> parmEquipas)
			throws SQLException {
		if (parmEquipas.isEmpty()) {
			return new LinkedHashSet<>();
		}
		Set<Integer> escolha = escaloesTreinadores(conn, parmTenant, parmTipo);
		if (escolha.isEmpty()) {
			return new LinkedHashSet<>(parmEquipas);
		}
		List<Integer> ids = new ArrayList<>(new LinkedHashSet<>(parmEquipas));
		Map<Integer, Integer> escalaoPorEquipa = new HashMap<>();
		try (PreparedStatement ps = conn.prepareStatement(
				"select ee.id, ee.id_escalao from escalao_epoca ee where ee.id in (" + marcadores(ids.size()) + ")")) {
			for (int i = 0; i < ids.size(); i++) {
				ps.setInt(i + 1, ids.get(i));
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					escalaoPorEquipa.put(rs.getInt(1), inteiro(rs, "id_escalao"));
				}
			}
		}
		return filtraEquipas(parmEquipas, escolha, escalaoPorEquipa);
	}

	/** Puro: escolha vazia = todas; senao so as equipas cujo escalao esta escolhido (sem escalao fica de fora). */
	static Set<Integer> filtraEquipas(Collection<Integer> parmEquipas, Set<Integer> parmEscolha,
			Map<Integer, Integer> parmEscalaoPorEquipa) {
		Set<Integer> permitidas = new LinkedHashSet<>();
		for (Integer e : parmEquipas) {
			Integer escalao = parmEscalaoPorEquipa.get(e);
			if (parmEscolha.isEmpty() || (escalao != null && parmEscolha.contains(escalao))) {
				permitidas.add(e);
			}
		}
		return permitidas;
	}

	/** Puro: sem duplicados, sem nulos e no maximo 100. */
	static List<Integer> escolhaValida(List<Integer> parmEscolha) {
		if (parmEscolha.stream().anyMatch(java.util.Objects::isNull)) { // List.of().contains(null) lanca NPE
			throw new PedidoInvalidoException("Equipa inválida.");
		}
		List<Integer> escolha = new ArrayList<>(new LinkedHashSet<>(parmEscolha));
		if (escolha.size() > MAX_ESCALOES) {
			throw new PedidoInvalidoException("Demasiadas equipas.");
		}
		return escolha;
	}

	/** T1: escaloes com equipa na epoca ativa (ativo) e os gravados sem equipa ativa, por nome. */
	private static List<WahaEscalaoData> escaloes(Connection conn, int parmTenant) throws SQLException {
		// duas equipas do mesmo escalao na epoca: uma so caixa com os dois nomes (limitacao aceite, §9)
		Map<Integer, Set<String>> nomes = new LinkedHashMap<>();
		try (PreparedStatement ps = conn.prepareStatement("select ee.id_escalao, coalesce(nullif(ee.nome, ''), es.nome) "
				+ "nome from escalao_epoca ee inner join epoca e on e.id = ee.id_epoca left join escalao es on es.id = "
				+ "ee.id_escalao where e.tenant_id = ? and e.estado = '1' and ee.id_escalao is not null")) { // ordem feita em Java
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					Set<String> n = nomes.computeIfAbsent(rs.getInt("id_escalao"), k -> new LinkedHashSet<>());
					if (rs.getString("nome") != null) {
						n.add(rs.getString("nome"));
					}
				}
			}
		}
		Map<Integer, WahaEscalaoData> porId = new LinkedHashMap<>();
		for (Map.Entry<Integer, Set<String>> n : nomes.entrySet()) {
			WahaEscalaoData d = new WahaEscalaoData();
			d.setIdEscalao(n.getKey());
			d.setNome(String.join(", ", n.getValue()));
			d.setAtivo(true);
			porId.put(d.getIdEscalao(), d);
		}
		try (PreparedStatement ps = conn.prepareStatement("select distinct x.id_escalao, es.nome from waha_tipo_escalao x "
				+ "inner join waha_tipo t on t.id = x.id_tipo left join escalao es on es.id = x.id_escalao "
				+ "where t.tenant_id = ?")) {
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					if (!porId.containsKey(rs.getInt("id_escalao"))) {
						WahaEscalaoData d = new WahaEscalaoData();
						d.setIdEscalao(rs.getInt("id_escalao"));
						d.setNome(rs.getString("nome") == null ? "" : rs.getString("nome"));
						d.setAtivo(false);
						porId.put(d.getIdEscalao(), d);
					}
				}
			}
		}
		List<WahaEscalaoData> lista = new ArrayList<>(porId.values());
		lista.sort(java.util.Comparator.comparing(WahaEscalaoData::getNome, String.CASE_INSENSITIVE_ORDER));
		return lista;
	}

	// ==================== c) processar um evento (thread waha-eventos) ====================

	private void processa(Evento parmEvento) {
		int tenant = parmEvento.tenant();
		try (Connection conn = dbUtils.getConnection()) {
			WahaFormato.Tipo tipo = WahaFormato.tipo(parmEvento.tipo());
			if (tipo == null) {
				return;
			}
			ConfigTipo config = configTipo(conn, tenant, tipo.codigo());
			if (!WAHA.equals(config.canal())) {
				return;
			}
			Integer idSessao = null;
			boolean sessaoAtiva = false;
			if (config.idSessao() != null) {
				try (PreparedStatement ps = conn.prepareStatement(
						"select estado from waha_sessao where id = ? and tenant_id = ?")) {
					ps.setInt(1, config.idSessao());
					ps.setInt(2, tenant);
					try (ResultSet rs = ps.executeQuery()) {
						if (rs.next()) {
							idSessao = config.idSessao();
							sessaoAtiva = "1".equals(rs.getString("estado"));
						}
					}
				}
			}
			boolean silencio = emSilencio(conn, tenant);
			List<Destino> destinos = WahaFormato.staff(tipo) ? destinosStaff(conn, parmEvento, config)
					: destinosAtletas(conn, parmEvento);
			if (destinos.isEmpty()) {
				log.info("WahaNotificacao | evento | tenant:{} tipo:{} ref:{} sem destinos", tenant, tipo.codigo(),
						parmEvento.idReferencia());
				return;
			}
			String clube = whatsappHelper.clube(tenant);
			String nomeTenant = whatsappHelper.nameTenant(tenant);
			String link = nomeTenant == null ? "" : "https://sm.com.pt/" + nomeTenant;
			int idEvento;
			try (PreparedStatement ps = conn.prepareStatement("insert into waha_evento (tenant_id, tipo, id_referencia, "
					+ "descricao, datacriacao, id_utilizador) values (?, ?, ?, ?, now(), ?)",
					Statement.RETURN_GENERATED_KEYS)) {
				ps.setInt(1, tenant);
				ps.setString(2, tipo.codigo());
				setInteger(ps, 3, parmEvento.idReferencia());
				ps.setString(4, corta(parmEvento.descricao(), 100));
				setInteger(ps, 5, parmEvento.idUtilizador());
				ps.executeUpdate();
				try (ResultSet rs = ps.getGeneratedKeys()) {
					rs.next();
					idEvento = rs.getInt(1);
				}
			}
			WahaFormato.Duplicados duplicados = new WahaFormato.Duplicados();
			Map<String, Integer> estados = new TreeMap<>();
			try (PreparedStatement ps = conn.prepareStatement("insert into waha_envio (id_evento, id_sessao, tipo_pessoa, "
					+ "id_pessoa, tipo_entrada, id_entrada, contacto, numero_mascarado, numero_envio, texto, tamanho_texto, "
					+ "estado, reenvios, datacriacao) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, 0, now())")) {
				for (Destino d : destinos) {
					String numero = WhatsappFormato.normaliza(d.guardado());
					String texto = null;
					String estado;
					if (d.inativo()) {
						estado = WahaFormato.INATIVO;
					} else if (WhatsappFormato.vazio(d.guardado())) {
						estado = WahaFormato.SEM_NUMERO;
					} else if (numero == null) {
						estado = WahaFormato.NUMERO_INVALIDO;
					} else {
						Map<String, String> v = new HashMap<>();
						tipo.variaveis().forEach(n -> v.put(n, ""));
						v.putAll(parmEvento.comuns());
						v.putAll(d.proprias());
						v.put("nome", d.nome());
						if (d.atleta() != null) {
							v.put("atleta", d.atleta());
						}
						v.put("clube", clube);
						v.put("link", link);
						texto = WahaFormato.aplica(config.modelo(), v);
						String pessoa = (JOGADOR.equals(d.tipoPessoa()) ? "J:" : STAFF.equals(d.tipoPessoa()) ? "S:" : "U:")
								+ d.idPessoa();
						estado = !duplicados.novo(pessoa, numero, texto) ? WahaFormato.DUPLICADO
								: !sessaoAtiva ? WahaFormato.SEM_SESSAO
										: silencio ? WahaFormato.EM_ESPERA : WahaFormato.EM_FILA;
					}
					// D11: texto e numero so nas que ainda podem sair
					boolean guarda = WahaFormato.SEM_SESSAO.equals(estado) || WahaFormato.EM_ESPERA.equals(estado)
							|| WahaFormato.EM_FILA.equals(estado);
					ps.setInt(1, idEvento);
					setInteger(ps, 2, idSessao);
					ps.setString(3, d.tipoPessoa());
					ps.setInt(4, d.idPessoa());
					ps.setString(5, d.tipoEntrada());
					setInteger(ps, 6, d.idEntrada());
					ps.setString(7, d.contacto());
					ps.setString(8, numero == null ? null : WhatsappFormato.mascara(numero));
					ps.setString(9, guarda ? numero : null);
					ps.setString(10, guarda ? texto : null);
					setInteger(ps, 11, texto == null ? null : WahaFormato.tamanho(texto));
					ps.setString(12, estado);
					ps.addBatch();
					estados.merge(estado, 1, Integer::sum);
				}
				ps.executeBatch();
			}
			log.info("WahaNotificacao | evento | tenant:{} tipo:{} ref:{} evento:{} estados:{}", tenant, tipo.codigo(),
					parmEvento.idReferencia(), idEvento, estados);
		} catch (Exception e) {
			log.error("WahaNotificacao | evento | tenant:{} tipo:{} ref:{} Erro: {}", tenant, parmEvento.tipo(),
					parmEvento.idReferencia(), e.getClass().getSimpleName());
		}
	}

	/** D17: lista Atleta/Pai/Mae da Meta (publicacao) ou so os atletas do evento cobertos por ela. */
	private List<Destino> destinosAtletas(Connection conn, Evento parmEvento) throws SQLException {
		List<Destino> destinos = new ArrayList<>();
		for (WhatsappHelper.Destino d : whatsappHelper.destinos(conn, parmEvento.tenant(), parmEvento.equipasPublicacao(),
				parmEvento.porAtleta().keySet())) {
			Map<String, String> proprias = JOGADOR.equals(d.tipoPessoa())
					? parmEvento.porAtleta().getOrDefault(d.idPessoa(), Map.of())
					: Map.of();
			destinos.add(new Destino(d.tipoPessoa(), d.idPessoa(), d.tipoEntrada(), d.idEntrada(), d.contacto(), d.nome(),
					d.atleta(), d.numeroGuardado(), d.inativo(), proprias));
		}
		return destinos;
	}

	/**
	 * D29/D30: TREINADOR de porTreinador (os ADMIN da equipa entram so pelo grupo ADMIN) e ADMIN de porAdmin, segundo as
	 * caixas do tipo; sem o autor. Numero = ficha de staff da conta (ou o jogador ligado a ela).
	 */
	private List<Destino> destinosStaff(Connection conn, Evento parmEvento, ConfigTipo parmConfig) throws SQLException {
		Set<Integer> contas = new LinkedHashSet<>();
		if (parmConfig.treinadores()) {
			contas.addAll(parmEvento.porTreinador().keySet());
		}
		if (parmConfig.admins()) {
			contas.addAll(parmEvento.porAdmin().keySet());
		}
		if (parmEvento.idUtilizador() != null) {
			contas.remove(parmEvento.idUtilizador());
		}
		List<Destino> destinos = new ArrayList<>();
		for (ContaStaff c : contasStaff(conn, parmEvento.tenant(), contas)) {
			Map<String, String> proprias;
			if (parmConfig.treinadores() && TREINADOR.equals(c.perfil) && parmEvento.porTreinador().containsKey(c.id)) {
				proprias = parmEvento.porTreinador().get(c.id);
			} else if (parmConfig.admins() && ADMIN.equals(c.perfil) && parmEvento.porAdmin().containsKey(c.id)) {
				proprias = parmEvento.porAdmin().get(c.id);
			} else {
				continue;
			}
			destinos.add(new Destino(UTILIZADOR, c.id, null, null, c.perfil, c.nome, null, c.semFicha ? null : c.telemovel,
					!c.semFicha && !c.fichaAtiva, proprias));
		}
		return destinos;
	}

	private static final class ContaStaff {
		int id;
		String nome;
		String perfil;
		boolean semFicha;
		boolean fichaAtiva;
		String telemovel;
	}

	/** Contas ativas do tenant com a ficha de staff (do mesmo tenant) e o telemovel segundo a regra da Meta. */
	private static List<ContaStaff> contasStaff(Connection conn, int parmTenant, Collection<Integer> parmIds)
			throws SQLException {
		List<ContaStaff> lista = new ArrayList<>();
		if (parmIds.isEmpty()) {
			return lista;
		}
		try (PreparedStatement ps = conn.prepareStatement("select u.id, u.nome, upper(u.perfil) as perfil, s.id as sid, "
				+ "s.estado as sestado, case when j.id is not null then j.telemovel else s.telemovel end as telemovel "
				+ "from utilizadores u left join staff s on s.id = u.id_staff and s.tenant_id = u.tenant_id "
				+ "left join jogador j on j.id = s.id_jogador and j.tenant_id = u.tenant_id "
				+ "where u.tenant_id = ? and u.estado = '1' and u.id in (" + marcadores(parmIds.size()) + ") order by u.id")) {
			int i = 1;
			ps.setInt(i++, parmTenant);
			for (Integer id : parmIds) {
				ps.setInt(i++, id);
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					ContaStaff c = new ContaStaff();
					c.id = rs.getInt("id");
					c.nome = rs.getString("nome");
					c.perfil = rs.getString("perfil");
					rs.getInt("sid");
					c.semFicha = rs.wasNull();
					c.fichaAtiva = rs.getInt("sestado") == 1;
					c.telemovel = rs.getString("telemovel");
					lista.add(c);
				}
			}
		}
		return lista;
	}

	// ==================== d) agendador e envio ====================

	/** D12: no arranque, EM_FILA -> NAO_ENVIADA_REINICIO e EM_ENVIO -> FALHOU; EM_ESPERA mantem-se. */
	private void recupera() {
		try (Connection conn = dbUtils.getConnection()) {
			int fila;
			int envio;
			try (PreparedStatement ps = conn.prepareStatement("update waha_envio set estado = ? where estado = ?")) {
				ps.setString(1, WahaFormato.NAO_ENVIADA_REINICIO);
				ps.setString(2, WahaFormato.EM_FILA);
				fila = ps.executeUpdate();
			}
			try (PreparedStatement ps = conn.prepareStatement("update waha_envio set estado = ?, erro = ? where estado = ?")) {
				ps.setString(1, WahaFormato.FALHOU);
				ps.setString(2, ERRO_REINICIO);
				ps.setString(3, WahaFormato.EM_ENVIO);
				envio = ps.executeUpdate();
			}
			recuperado = true;
			if (fila + envio > 0) {
				log.info("WahaNotificacao | arranque | naoEnviadas:{} falhadas:{}", fila, envio);
			}
		} catch (Exception e) {
			erroTick("arranque", e);
		}
	}

	private void tick() {
		try {
			if (!recuperado) {
				recupera();
				if (!recuperado) {
					return;
				}
			}
			long agora = System.currentTimeMillis();
			if (agora - ultimaLimpeza >= 3_600_000L) {
				limpa();
				ultimaLimpeza = agora;
			}
			List<Integer> sessoes = new ArrayList<>();
			try (Connection conn = dbUtils.getConnection();
					PreparedStatement ps = conn.prepareStatement("select distinct id_sessao from waha_envio "
							+ "where estado in (?, ?) and id_sessao is not null")) {
				ps.setString(1, WahaFormato.EM_FILA);
				ps.setString(2, WahaFormato.EM_ESPERA);
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						sessoes.add(rs.getInt(1));
					}
				}
			}
			for (Integer idSessao : sessoes) {
				if (emCurso.add(idSessao)) {
					try {
						envio.execute(() -> {
							try {
								enviaSessao(idSessao);
							} catch (Exception e) {
								erroTick("envio", e);
							} finally {
								emCurso.remove(idSessao);
							}
						});
					} catch (RejectedExecutionException e) {
						emCurso.remove(idSessao);
					}
				}
			}
		} catch (Exception e) {
			erroTick("tick", e);
		}
	}

	/** D11: textos e numeros fora da fila com mais de 7 dias deixam de estar guardados. */
	private void limpa() throws SQLException {
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("update waha_envio set texto = null, numero_envio = null "
						+ "where (texto is not null or numero_envio is not null) and estado not in (?, ?, ?) "
						+ "and datacriacao < now() - interval 7 day")) {
			ps.setString(1, WahaFormato.EM_FILA);
			ps.setString(2, WahaFormato.EM_ESPERA);
			ps.setString(3, WahaFormato.EM_ENVIO);
			int n = ps.executeUpdate();
			if (n > 0) {
				log.info("WahaNotificacao | limpeza | textos:{}", n);
			}
		}
	}

	/** No maximo um log de erro por minuto. */
	private void erroTick(String parmFase, Exception e) {
		long agora = System.currentTimeMillis();
		long anterior = ultimoErro.get();
		if (agora - anterior >= 60_000L && ultimoErro.compareAndSet(anterior, agora)) {
			log.error("WahaNotificacao | {} | Erro: {}", parmFase, e.getClass().getSimpleName());
		}
	}

	/** D9/D19: uma mensagem de cada vez, por id, ate a fila da sessao acabar. */
	private void enviaSessao(int parmIdSessao) throws SQLException {
		while (!Thread.currentThread().isInterrupted()) {
			int id;
			String estadoLinha;
			String numero;
			String texto;
			String nomeSessao;
			boolean sessaoAtiva;
			int tenant;
			try (Connection conn = dbUtils.getConnection()) {
				try (PreparedStatement ps = conn.prepareStatement("select v.id, v.estado, v.numero_envio, v.texto, "
						+ "s.nome_sessao, s.estado as sestado, s.tenant_id from waha_envio v inner join waha_sessao s on "
						+ "s.id = v.id_sessao where v.id_sessao = ? and v.estado in (?, ?) order by v.id limit 1")) {
					ps.setInt(1, parmIdSessao);
					ps.setString(2, WahaFormato.EM_FILA);
					ps.setString(3, WahaFormato.EM_ESPERA);
					try (ResultSet rs = ps.executeQuery()) {
						if (!rs.next()) {
							return;
						}
						id = rs.getInt("id");
						estadoLinha = rs.getString("estado");
						numero = rs.getString("numero_envio");
						texto = rs.getString("texto");
						nomeSessao = rs.getString("nome_sessao");
						sessaoAtiva = "1".equals(rs.getString("sestado"));
						tenant = rs.getInt("tenant_id");
					}
				}
				if (emSilencio(conn, tenant)) {
					mudaPendentes(conn, parmIdSessao, List.of(WahaFormato.EM_FILA), WahaFormato.EM_ESPERA);
					return;
				}
				if (!sessaoAtiva) {
					mudaPendentes(conn, parmIdSessao, List.of(WahaFormato.EM_FILA, WahaFormato.EM_ESPERA),
							WahaFormato.SEM_SESSAO);
					return;
				}
			}
			// fora da ligacao a BD: a chamada a WAHA pode demorar
			if (!"WORKING".equals(wahaHelper.estadoSessao(nomeSessao))) {
				try (Connection conn = dbUtils.getConnection()) {
					int n = mudaPendentes(conn, parmIdSessao, List.of(WahaFormato.EM_FILA, WahaFormato.EM_ESPERA),
							WahaFormato.SESSAO_NAO_LIGADA);
					log.info("WahaNotificacao | sessao nao ligada | sessao:{} pendentes:{}", parmIdSessao, n);
				}
				return;
			}
			try (Connection conn = dbUtils.getConnection();
					PreparedStatement ps = conn.prepareStatement("update waha_envio set estado = ?, data_envio = now() "
							+ "where id = ? and estado = ?")) {
				ps.setString(1, WahaFormato.EM_ENVIO);
				ps.setInt(2, id);
				ps.setString(3, estadoLinha);
				if (ps.executeUpdate() == 0) {
					continue; // mudou entretanto
				}
			}
			WahaHelper.Envio r = numero == null || texto == null
					? new WahaHelper.Envio(WahaFormato.FALHOU, null, "Mensagem sem texto guardado.")
					: wahaHelper.envia(nomeSessao, numero, texto);
			boolean enviado = WahaFormato.ENVIADO.equals(r.estado()) || WahaFormato.ENTREGUE.equals(r.estado())
					|| WahaFormato.LIDO.equals(r.estado());
			boolean guarda = WahaFormato.FALHOU.equals(r.estado());
			try (Connection conn = dbUtils.getConnection();
					PreparedStatement ps = conn.prepareStatement("update waha_envio set estado = ?, id_mensagem = ?, "
							+ "erro = ?, data_enviado = if(? = 1, now(), null), texto = if(? = 1, texto, null), "
							+ "numero_envio = if(? = 1, numero_envio, null) where id = ? and estado = ?")) {
				ps.setString(1, r.estado());
				ps.setString(2, r.idMensagem());
				ps.setString(3, corta(r.erro(), 255));
				ps.setInt(4, enviado ? 1 : 0);
				ps.setInt(5, guarda ? 1 : 0);
				ps.setInt(6, guarda ? 1 : 0);
				ps.setInt(7, id);
				ps.setString(8, WahaFormato.EM_ENVIO);
				ps.executeUpdate();
			}
			try {
				Thread.sleep(ThreadLocalRandom.current().nextLong(3000, 8001));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return;
			}
		}
	}

	private static int mudaPendentes(Connection conn, int parmIdSessao, List<String> parmDe, String parmPara)
			throws SQLException {
		try (PreparedStatement ps = conn.prepareStatement("update waha_envio set estado = ? where id_sessao = ? "
				+ "and estado in (" + marcadores(parmDe.size()) + ")")) {
			int i = 1;
			ps.setString(i++, parmPara);
			ps.setInt(i++, parmIdSessao);
			for (String de : parmDe) {
				ps.setString(i++, de);
			}
			return ps.executeUpdate();
		}
	}

	// ==================== configuracao do clube ====================

	private static WahaConfigData leConfig(Connection conn, int parmTenant) throws SQLException {
		WahaConfigData c = new WahaConfigData();
		c.setSilencio(false);
		c.setSilencioInicio(SILENCIO_INICIO);
		c.setSilencioFim(SILENCIO_FIM);
		c.setReenvioManual(true);
		try (PreparedStatement ps = conn.prepareStatement("select c.silencio, c.silencio_inicio, c.silencio_fim, "
				+ "c.reenvio_manual, c.data_alteracao, u.nome from waha_config c left join utilizadores u on u.id = "
				+ "c.id_utilizador_alteracao and u.tenant_id = c.tenant_id where c.tenant_id = ?")) {
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					c.setSilencio("1".equals(rs.getString("silencio")));
					c.setSilencioInicio(hhmm(rs.getString("silencio_inicio")));
					c.setSilencioFim(hhmm(rs.getString("silencio_fim")));
					c.setReenvioManual("1".equals(rs.getString("reenvio_manual")));
					c.setDataAlteracao(formata(rs.getTimestamp("data_alteracao")));
					c.setAlteradoPor(rs.getString("nome"));
				}
			}
		}
		c.setEmSilencioAgora(c.getSilencio() && WahaFormato.emSilencio(LocalTime.now(LISBOA),
				LocalTime.parse(c.getSilencioInicio()), LocalTime.parse(c.getSilencioFim())));
		return c;
	}

	private static boolean emSilencio(Connection conn, int parmTenant) throws SQLException {
		return leConfig(conn, parmTenant).isEmSilencioAgora();
	}

	private static String hhmm(String parmTime) {
		return parmTime == null || parmTime.length() < 5 ? parmTime : parmTime.substring(0, 5);
	}

	// ==================== e) rotas T1-T5 ====================

	/** T1. */
	public WahaNotificacoesData notificacoes(int parmTenant) {
		try (Connection conn = dbUtils.getConnection()) {
			WahaNotificacoesData d = new WahaNotificacoesData();
			d.setConfig(leConfig(conn, parmTenant));
			d.setTipos(tipos(conn, parmTenant, null));
			d.setEscaloes(escaloes(conn, parmTenant));
			try (PreparedStatement ps = conn.prepareStatement(
					"select 1 from whatsapp_destinatario where tenant_id = ? limit 1")) {
				ps.setInt(1, parmTenant);
				try (ResultSet rs = ps.executeQuery()) {
					d.setSemDestinatarios(!rs.next());
				}
			}
			d.setTreinadoresSemNumero(semNumero(conn, parmTenant, false));
			d.setAdminsSemNumero(semNumero(conn, parmTenant, true));
			d.setClube(whatsappHelper.clube(parmTenant));
			String nome = whatsappHelper.nameTenant(parmTenant);
			d.setLink(nome == null ? "" : "https://sm.com.pt/" + nome);
			// clube e link do proprio tenant nos exemplos: a pre-visualizacao e o teste levam o cartao deste clube
			for (WahaTipoData t : d.getTipos()) {
				Map<String, String> exemplos = new LinkedHashMap<>(t.getExemplos());
				if (d.getClube() != null && !d.getClube().isEmpty()) {
					exemplos.computeIfPresent("clube", (k, v) -> d.getClube());
				}
				if (!d.getLink().isEmpty()) {
					exemplos.computeIfPresent("link", (k, v) -> d.getLink());
				}
				t.setExemplos(exemplos);
			}
			return d;
		} catch (SQLException e) {
			throw erroBD("notificacoes", e);
		}
	}

	/** Contas ativas que nao vao receber (sem ficha, ficha inativa ou numero invalido): TREINADOR com equipa na epoca
	 * ativa (parmAdmin false) ou todos os ADMIN do tenant (true). */
	private static int semNumero(Connection conn, int parmTenant, boolean parmAdmin) throws SQLException {
		List<Integer> ids = new ArrayList<>();
		try (PreparedStatement ps = conn.prepareStatement(parmAdmin
				? "select u.id from utilizadores u where u.tenant_id = ? and u.estado = '1' and upper(u.perfil) = 'ADMIN'"
				: "select u.id from utilizadores u where u.tenant_id = ? and u.estado = '1' and upper(u.perfil) = "
						+ "'TREINADOR' and exists (select 1 from utilizadores_escalao ue inner join escalao_epoca ee on "
						+ "ee.id = ue.id_escalao_epoca inner join epoca e on e.id = ee.id_epoca where ue.id_utilizador = "
						+ "u.id and e.estado = '1' and e.tenant_id = u.tenant_id)")) {
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					ids.add(rs.getInt(1));
				}
			}
		}
		int n = 0;
		for (ContaStaff c : contasStaff(conn, parmTenant, ids)) {
			if (c.semFicha || !c.fichaAtiva || WhatsappFormato.normaliza(c.telemovel) == null) {
				n++;
			}
		}
		return n;
	}

	/** Os tipos do catalogo (ou so um) com a configuracao gravada. */
	private static List<WahaTipoData> tipos(Connection conn, int parmTenant, String parmSo) throws SQLException {
		Map<String, WahaTipoData> gravados = new HashMap<>();
		try (PreparedStatement ps = conn.prepareStatement("select t.tipo, t.canal, t.modelo, t.id_sessao, "
				+ "t.staff_treinadores, t.staff_admins, t.data_alteracao, u.nome, s.numero_ligado, s.numero_indicado, "
				+ "s.ultimo_estado, s.estado as sestado from waha_tipo t left join utilizadores u on u.id = "
				+ "t.id_utilizador_alteracao and u.tenant_id = t.tenant_id left join waha_sessao s on s.id = t.id_sessao "
				+ "and s.tenant_id = t.tenant_id where t.tenant_id = ?")) {
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					WahaTipoData d = new WahaTipoData();
					d.setCanal(rs.getString("canal"));
					d.setModelo(rs.getString("modelo"));
					d.setIdSessao(inteiro(rs, "id_sessao"));
					d.setStaffTreinadores("1".equals(rs.getString("staff_treinadores")));
					d.setStaffAdmins("1".equals(rs.getString("staff_admins")));
					d.setDataAlteracao(formata(rs.getTimestamp("data_alteracao")));
					d.setAlteradoPor(rs.getString("nome"));
					if (d.getIdSessao() != null) {
						d.setSessaoNumero(WahaHelper.nacional(rs.getString("numero_ligado") != null
								? rs.getString("numero_ligado") : rs.getString("numero_indicado")));
						d.setSessaoEstado(rs.getString("ultimo_estado"));
						d.setSessaoRemovida(!"1".equals(rs.getString("sestado")));
					}
					gravados.put(rs.getString("tipo"), d);
				}
			}
		}
		Map<String, List<Integer>> escolhas = new HashMap<>();
		try (PreparedStatement ps = conn.prepareStatement("select t.tipo, x.id_escalao from waha_tipo_escalao x inner join "
				+ "waha_tipo t on t.id = x.id_tipo where t.tenant_id = ? order by x.id_escalao")) {
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					escolhas.computeIfAbsent(rs.getString("tipo"), k -> new ArrayList<>()).add(rs.getInt("id_escalao"));
				}
			}
		}
		List<WahaTipoData> lista = new ArrayList<>();
		for (WahaFormato.Tipo t : WahaFormato.TIPOS) {
			if (parmSo != null && !parmSo.equals(t.codigo())) {
				continue;
			}
			WahaTipoData d = gravados.get(t.codigo());
			if (d == null) {
				d = new WahaTipoData();
				d.setCanal(omissao(t.codigo()));
				d.setStaffTreinadores(true);
				d.setStaffAdmins(true);
			}
			d.setTipo(t.codigo());
			d.setRotulo(t.rotulo());
			d.setPublico(t.publico());
			d.setPermiteMeta(PUBLICACAO.equals(t.codigo()));
			d.setModeloSugerido(t.sugerido());
			d.setVariaveis(t.variaveis());
			d.setExemplos(t.exemplos());
			if (!WahaFormato.staff(t)) {
				d.setStaffTreinadores(null);
				d.setStaffAdmins(null);
				d.setEscaloesTreinadores(null);
			} else {
				d.setEscaloesTreinadores(escolhas.getOrDefault(t.codigo(), new ArrayList<>()));
			}
			lista.add(d);
		}
		return lista;
	}

	/** T2. */
	public WahaTipoData gravaTipo(Identidade parmIdentidade, PedidoWahaTipoData parmPedido) {
		WahaFormato.Tipo tipo = WahaFormato.tipo(parmPedido.getTipo());
		if (tipo == null) {
			throw new PedidoInvalidoException("Tipo de mensagem inválido.");
		}
		String canal = parmPedido.getCanal();
		if (canal == null || !CANAIS.contains(canal)) {
			throw new PedidoInvalidoException("Canal inválido.");
		}
		if (META.equals(canal) && !PUBLICACAO.equals(tipo.codigo())) {
			throw new PedidoInvalidoException("Este tipo só pode ser enviado pela WAHA ou não ser enviado.");
		}
		String modelo = parmPedido.getModelo() == null || parmPedido.getModelo().isBlank() ? null : parmPedido.getModelo();
		if (WahaFormato.tamanho(modelo) > WahaFormato.MAX_MODELO) {
			throw new PedidoInvalidoException("O modelo tem mais de 1000 caracteres.");
		}
		String invalida = WahaFormato.variavelInvalida(tipo, modelo);
		if (invalida != null) {
			throw new PedidoInvalidoException("Variável desconhecida: " + invalida + ".");
		}
		int tenant = parmIdentidade.getTenantId();
		try (Connection conn = dbUtils.getConnection()) {
			if (parmPedido.getIdSessao() != null) {
				try (PreparedStatement ps = conn.prepareStatement(
						"select 1 from waha_sessao where id = ? and tenant_id = ? and estado = '1'")) {
					ps.setInt(1, parmPedido.getIdSessao());
					ps.setInt(2, tenant);
					try (ResultSet rs = ps.executeQuery()) {
						if (!rs.next()) {
							throw new PedidoInvalidoException(MSG_SESSAO);
						}
					}
				}
			}
			ConfigTipo atual = configTipo(conn, tenant, tipo.codigo());
			boolean staff = WahaFormato.staff(tipo);
			// ausentes (ou fora dos tipos de staff) mantem-se
			boolean treinadores = staff && parmPedido.getStaffTreinadores() != null ? parmPedido.getStaffTreinadores()
					: atual.treinadores();
			boolean admins = staff && parmPedido.getStaffAdmins() != null ? parmPedido.getStaffAdmins() : atual.admins();
			if (WAHA.equals(canal)) {
				if (modelo == null) {
					throw new PedidoInvalidoException("Escreva o modelo da mensagem.");
				}
				if (parmPedido.getIdSessao() == null) {
					throw new PedidoInvalidoException("Escolha a sessão de origem.");
				}
				if (staff && !treinadores && !admins) {
					throw new PedidoInvalidoException("Escolha pelo menos um grupo de destinatários.");
				}
			}
			// escaloesTreinadores ausente (ou fora dos tipos de staff) = nao mexe; [] = todas; validado antes de escrever
			List<Integer> escolha = staff && parmPedido.getEscaloesTreinadores() != null
					? escolhaValida(parmPedido.getEscaloesTreinadores()) : null;
			if (escolha != null && !escolha.isEmpty()) {
				Set<Integer> doTenant = new HashSet<>();
				try (PreparedStatement ps = conn.prepareStatement("select distinct ee.id_escalao from escalao_epoca ee "
						+ "inner join epoca e on e.id = ee.id_epoca where e.tenant_id = ? and ee.id_escalao in ("
						+ marcadores(escolha.size()) + ") "
						// ja gravados neste tipo continuam validos (equipa apagada): senao nao se grava mais nada do tipo
						+ "union select wte.id_escalao from waha_tipo_escalao wte inner join waha_tipo wt on wt.id = "
						+ "wte.id_tipo where wt.tenant_id = ? and wt.tipo = ? and wte.id_escalao in ("
						+ marcadores(escolha.size()) + ")")) {
					int n = escolha.size();
					ps.setInt(1, tenant);
					ps.setInt(n + 2, tenant);
					ps.setString(n + 3, tipo.codigo());
					for (int i = 0; i < n; i++) {
						ps.setInt(i + 2, escolha.get(i));
						ps.setInt(i + n + 4, escolha.get(i));
					}
					try (ResultSet rs = ps.executeQuery()) {
						while (rs.next()) {
							doTenant.add(rs.getInt(1));
						}
					}
				}
				if (doTenant.size() != escolha.size()) {
					throw new PedidoInvalidoException("Equipa inválida.");
				}
			}
			conn.setAutoCommit(false);
			try {
				try (PreparedStatement ps = conn.prepareStatement("insert into waha_tipo (tenant_id, tipo, canal, modelo, "
						+ "id_sessao, staff_treinadores, staff_admins, data_alteracao, id_utilizador_alteracao) "
						+ "values (?, ?, ?, ?, ?, ?, ?, now(), ?) on duplicate key update canal = values(canal), "
						+ "modelo = values(modelo), id_sessao = values(id_sessao), staff_treinadores = "
						+ "values(staff_treinadores), staff_admins = values(staff_admins), data_alteracao = now(), "
						+ "id_utilizador_alteracao = values(id_utilizador_alteracao)")) {
					ps.setInt(1, tenant);
					ps.setString(2, tipo.codigo());
					ps.setString(3, canal);
					ps.setString(4, modelo);
					setInteger(ps, 5, parmPedido.getIdSessao());
					ps.setString(6, treinadores ? "1" : "0");
					ps.setString(7, admins ? "1" : "0");
					ps.setInt(8, parmIdentidade.getIdUtilizador());
					ps.executeUpdate();
				}
				if (escolha != null) {
					int idTipo;
					try (PreparedStatement ps = conn.prepareStatement(
							"select id from waha_tipo where tenant_id = ? and tipo = ?")) {
						ps.setInt(1, tenant);
						ps.setString(2, tipo.codigo());
						try (ResultSet rs = ps.executeQuery()) {
							if (!rs.next()) {
								throw new SQLException("waha_tipo sem linha depois do upsert");
							}
							idTipo = rs.getInt(1);
						}
					}
					try (PreparedStatement ps = conn.prepareStatement("delete from waha_tipo_escalao where id_tipo = ?")) {
						ps.setInt(1, idTipo);
						ps.executeUpdate();
					}
					if (!escolha.isEmpty()) {
						try (PreparedStatement ps = conn.prepareStatement(
								"insert into waha_tipo_escalao (id_tipo, id_escalao) values (?, ?)")) {
							for (Integer e : escolha) {
								ps.setInt(1, idTipo);
								ps.setInt(2, e);
								ps.addBatch();
							}
							ps.executeBatch();
						}
					}
				}
				conn.commit();
			} catch (SQLException | RuntimeException e) {
				conn.rollback();
				throw e;
			} finally {
				conn.setAutoCommit(true);
			}
			return tipos(conn, tenant, tipo.codigo()).get(0);
		} catch (SQLException e) {
			throw erroBD("gravaTipo", e);
		}
	}

	private static String hora(String parmHora) {
		if (parmHora == null || !parmHora.trim().matches("^([01]\\d|2[0-3]):[0-5]\\d$")) {
			throw new PedidoInvalidoException("Hora inválida: use HH:MM.");
		}
		return parmHora.trim();
	}

	/** T3. */
	public WahaConfigData gravaConfig(Identidade parmIdentidade, WahaConfigData parmPedido) {
		String inicio = hora(parmPedido.getSilencioInicio());
		String fim = hora(parmPedido.getSilencioFim());
		if (inicio.equals(fim)) {
			throw new PedidoInvalidoException("O início e o fim do silêncio não podem ser iguais.");
		}
		int tenant = parmIdentidade.getTenantId();
		try (Connection conn = dbUtils.getConnection()) {
			try (PreparedStatement ps = conn.prepareStatement("insert into waha_config (tenant_id, silencio, "
					+ "silencio_inicio, silencio_fim, reenvio_manual, data_alteracao, id_utilizador_alteracao) "
					+ "values (?, ?, ?, ?, ?, now(), ?) on duplicate key update silencio = values(silencio), "
					+ "silencio_inicio = values(silencio_inicio), silencio_fim = values(silencio_fim), "
					+ "reenvio_manual = values(reenvio_manual), data_alteracao = now(), "
					+ "id_utilizador_alteracao = values(id_utilizador_alteracao)")) {
				ps.setInt(1, tenant);
				ps.setString(2, Boolean.TRUE.equals(parmPedido.getSilencio()) ? "1" : "0");
				ps.setString(3, inicio + ":00");
				ps.setString(4, fim + ":00");
				ps.setString(5, Boolean.FALSE.equals(parmPedido.getReenvioManual()) ? "0" : "1");
				ps.setInt(6, parmIdentidade.getIdUtilizador());
				ps.executeUpdate();
			}
			return leConfig(conn, tenant);
		} catch (SQLException e) {
			throw erroBD("gravaConfig", e);
		}
	}

	/** T4: ultimos 200 do tenant (todos ou de um tipo). Nunca le o texto, o numero completo nem o id da mensagem. */
	public List<WahaEnvioData> listaEnvios(int parmTenant, String parmTipo) {
		boolean todos = "TODOS".equals(parmTipo);
		if (!todos && WahaFormato.tipo(parmTipo) == null) {
			throw new PedidoInvalidoException("Tipo de mensagem inválido.");
		}
		List<WahaEnvioData> lista = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			boolean reenvio = Boolean.TRUE.equals(leConfig(conn, parmTenant).getReenvioManual());
			try (PreparedStatement ps = conn.prepareStatement("select v.id, v.id_evento, v.datacriacao, ev.tipo, "
					+ "ev.descricao, v.contacto, v.numero_mascarado, s.numero_ligado, s.numero_indicado, v.estado, v.erro, "
					+ "v.data_envio, v.data_enviado, v.data_entregue, v.data_lido, v.tamanho_texto, v.reenvios, "
					+ "(v.texto is not null and v.numero_envio is not null and v.datacriacao >= now() - interval 7 day) "
					+ "as guardado, coalesce(nullif(j.nome, ''), j.nome_completo) as jnome, "
					+ "coalesce(nullif(st.nome, ''), st.nome_completo) as snome, uu.nome as unome "
					+ "from waha_envio v inner join waha_evento ev on ev.id = v.id_evento "
					+ "left join waha_sessao s on s.id = v.id_sessao and s.tenant_id = ev.tenant_id "
					+ "left join jogador j on v.tipo_pessoa = 'JOGADOR' and j.id = v.id_pessoa and j.tenant_id = ev.tenant_id "
					+ "left join staff st on v.tipo_pessoa = 'STAFF' and st.id = v.id_pessoa and st.tenant_id = ev.tenant_id "
					+ "left join utilizadores uu on v.tipo_pessoa = 'UTILIZADOR' and uu.id = v.id_pessoa "
					+ "and uu.tenant_id = ev.tenant_id where ev.tenant_id = ?" + (todos ? "" : " and ev.tipo = ?")
					+ " order by v.id desc limit 200")) {
				ps.setInt(1, parmTenant);
				if (!todos) {
					ps.setString(2, parmTipo);
				}
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						WahaEnvioData d = new WahaEnvioData();
						d.setId(rs.getInt("id"));
						d.setIdEvento(rs.getInt("id_evento"));
						d.setDataCriacao(formata(rs.getTimestamp("datacriacao")));
						d.setTipo(rs.getString("tipo"));
						d.setEvento(rs.getString("descricao"));
						String nome = rs.getString("jnome");
						if (nome == null) {
							nome = rs.getString("snome");
						}
						if (nome == null) {
							nome = rs.getString("unome");
						}
						d.setNome(nome);
						d.setContacto(rs.getString("contacto"));
						d.setNumeroMascarado(rs.getString("numero_mascarado"));
						d.setSessao(WahaHelper.nacional(rs.getString("numero_ligado") != null ? rs.getString("numero_ligado")
								: rs.getString("numero_indicado")));
						d.setEstado(rs.getString("estado"));
						d.setErro(rs.getString("erro"));
						d.setDataEnvio(formata(rs.getTimestamp("data_envio")));
						d.setDataEnviado(formata(rs.getTimestamp("data_enviado")));
						d.setDataEntregue(formata(rs.getTimestamp("data_entregue")));
						d.setDataLido(formata(rs.getTimestamp("data_lido")));
						d.setTamanhoTexto(inteiro(rs, "tamanho_texto"));
						d.setReenvios(rs.getInt("reenvios"));
						d.setReenviavel(reenvio && rs.getInt("guardado") == 1
								&& WahaFormato.REENVIAVEIS.contains(d.getEstado()));
						lista.add(d);
					}
				}
			}
		} catch (SQLException e) {
			throw erroBD("listaEnvios", e);
		}
		return lista;
	}

	/** T5 (D14): por linha ou por evento, pela sessao atual do tipo; devolve quantas voltaram a fila. */
	public int reenvia(Identidade parmIdentidade, PedidoWahaReenvioData parmPedido) {
		if (parmPedido.getIdEnvio() == null && parmPedido.getIdEvento() == null) {
			throw new PedidoInvalidoException("Indique o envio ou o evento.");
		}
		int tenant = parmIdentidade.getTenantId();
		try (Connection conn = dbUtils.getConnection()) {
			if (!Boolean.TRUE.equals(leConfig(conn, tenant).getReenvioManual())) {
				throw new ConflitoException("O reenvio manual está desligado.");
			}
			boolean porEnvio = parmPedido.getIdEnvio() != null;
			String tipo = null;
			Map<Integer, String> linhas = new LinkedHashMap<>();
			boolean existe = false;
			try (PreparedStatement ps = conn.prepareStatement("select v.id, v.estado, ev.tipo, "
					+ "(v.texto is not null and v.numero_envio is not null and v.datacriacao >= now() - interval 7 day) "
					+ "as guardado from waha_envio v inner join waha_evento ev on ev.id = v.id_evento "
					+ "where ev.tenant_id = ? and " + (porEnvio ? "v.id = ?" : "ev.id = ?") + " order by v.id")) {
				ps.setInt(1, tenant);
				ps.setInt(2, porEnvio ? parmPedido.getIdEnvio() : parmPedido.getIdEvento());
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						existe = true;
						tipo = rs.getString("tipo");
						if (rs.getInt("guardado") == 1 && WahaFormato.REENVIAVEIS.contains(rs.getString("estado"))) {
							linhas.put(rs.getInt("id"), rs.getString("estado"));
						}
					}
				}
			}
			if (!existe) {
				throw new PedidoInvalidoException("Envio inválido.");
			}
			if (linhas.isEmpty()) {
				throw new ConflitoException("Esta mensagem já não pode ser reenviada.");
			}
			Integer idSessao = null;
			try (PreparedStatement ps = conn.prepareStatement("select t.id_sessao from waha_tipo t inner join waha_sessao s "
					+ "on s.id = t.id_sessao and s.tenant_id = t.tenant_id and s.estado = '1' "
					+ "where t.tenant_id = ? and t.tipo = ?")) {
				ps.setInt(1, tenant);
				ps.setString(2, tipo);
				try (ResultSet rs = ps.executeQuery()) {
					if (rs.next()) {
						idSessao = rs.getInt(1);
					}
				}
			}
			if (idSessao == null) {
				throw new ConflitoException("O tipo não tem sessão de origem ativa.");
			}
			int n = 0;
			try (PreparedStatement ps = conn.prepareStatement("update waha_envio set estado = ?, id_sessao = ?, erro = null, "
					+ "id_mensagem = null, data_envio = null, data_enviado = null, data_entregue = null, data_lido = null, "
					+ "reenvios = least(reenvios + 1, 127), data_reenvio = now(), id_utilizador_reenvio = ? "
					+ "where id = ? and estado = ?")) {
				for (Map.Entry<Integer, String> l : linhas.entrySet()) {
					ps.setString(1, WahaFormato.EM_FILA);
					ps.setInt(2, idSessao);
					ps.setInt(3, parmIdentidade.getIdUtilizador());
					ps.setInt(4, l.getKey());
					ps.setString(5, l.getValue());
					n += ps.executeUpdate();
				}
			}
			log.info("WahaNotificacao | reenvio | tenant:{} utilizador:{} tipo:{} sessao:{} reenviados:{}", tenant,
					parmIdentidade.getIdUtilizador(), tipo, idSessao, n);
			return n;
		} catch (SQLException e) {
			throw erroBD("reenvia", e);
		}
	}

	// ==================== utilitarios ====================

	private static String marcadores(int parmN) {
		return String.join(",", Collections.nCopies(parmN, "?"));
	}

	private static void setInteger(PreparedStatement ps, int parmIndice, Integer parmValor) throws SQLException {
		if (parmValor == null) {
			ps.setNull(parmIndice, java.sql.Types.INTEGER);
		} else {
			ps.setInt(parmIndice, parmValor);
		}
	}

	private static Integer inteiro(ResultSet rs, String parmColuna) throws SQLException {
		int valor = rs.getInt(parmColuna);
		return rs.wasNull() ? null : valor;
	}

	private static String corta(String parmValor, int parmMax) {
		return parmValor != null && parmValor.length() > parmMax ? parmValor.substring(0, parmMax) : parmValor;
	}

	private static String formata(Timestamp parmData) {
		return parmData == null ? null : parmData.toLocalDateTime().format(DATA_HORA);
	}

	private static IllegalStateException erroBD(String parmMetodo, SQLException e) {
		log.error("WahaNotificacao | " + parmMetodo + " | Erro: " + e.getMessage(), e);
		return new IllegalStateException("Erro de base de dados.", e);
	}

	/** Self-check do filtro por escalao, sem BD: {@code java -cp "target/classes;<dependencias>" sm.core.helper.WahaNotificacaoHelper}. */
	public static void main(String[] args) {
		Map<Integer, Integer> escalao = new HashMap<>();
		escalao.put(10, 1); // E1 -> X
		escalao.put(20, 2); // E2 -> Y
		escalao.put(30, null); // equipa sem escalao
		List<Integer> equipas = List.of(10, 20, 30);
		confirma(filtraEquipas(equipas, Set.of(), escalao).equals(Set.of(10, 20, 30)), "vazio = todas");
		confirma(filtraEquipas(equipas, Set.of(2), escalao).equals(Set.of(20)), "so Y");
		confirma(filtraEquipas(equipas, Set.of(1, 2), escalao).equals(Set.of(10, 20)), "sem escalao fica de fora");
		confirma(filtraEquipas(List.of(10), Set.of(2), escalao).isEmpty(), "nenhuma sobra");
		confirma(filtraEquipas(List.of(99), Set.of(1), escalao).isEmpty(), "equipa desconhecida");
		confirma(filtraEquipas(List.of(), Set.of(1), escalao).isEmpty(), "sem equipas");
		confirma(escolhaValida(List.of(3, 5, 3)).equals(List.of(3, 5)), "sem duplicados");
		confirma(escolhaValida(List.of()).isEmpty(), "lista vazia");
		List<Integer> comNulo = new ArrayList<>(List.of(3));
		comNulo.add(null);
		confirma(lanca(() -> escolhaValida(comNulo)), "nulo rejeitado");
		List<Integer> cem = new ArrayList<>();
		for (int i = 1; i <= 101; i++) {
			cem.add(i);
		}
		confirma(lanca(() -> escolhaValida(cem)), "mais de 100");
		cem.remove(0);
		confirma(escolhaValida(cem).size() == 100, "100 aceites");
		System.out.println("WahaNotificacaoHelper self-check OK");
	}

	private static boolean lanca(Runnable parmAcao) {
		try {
			parmAcao.run();
			return false;
		} catch (PedidoInvalidoException e) {
			return true;
		}
	}

	private static void confirma(boolean parmCondicao, String parmCaso) {
		if (!parmCondicao) {
			throw new IllegalStateException("self-check falhou: " + parmCaso);
		}
	}
}
