package sm.core.helper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import sm.core.config.WhatsappProperties;
import sm.core.data.WhatsappConfigData;
import sm.core.data.WhatsappDestinatarioData;
import sm.core.data.WhatsappEnvioData;
import sm.core.data.WhatsappFichaData;
import sm.core.data.PedidoWhatsappTelemovelData;
import sm.core.security.AcessoNegadoException;
import sm.core.security.ConflitoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;
import sm.core.security.TipoRecurso;
import sm.core.utils.TenantProperties;

/**
 * Notificacoes por WhatsApp na publicacao do micro ciclo (desenho notificacoes-whatsapp B3): configuracao por clube,
 * destinatarios, registo de envios, cliente da Meta, mensagem de teste e envio assincrono numa thread propria.
 * Logs so com tenant, ids, estados e numeros mascarados: nunca token, Phone Number ID, URL, pedido ou resposta.
 */
@Component
public class WhatsappHelper {

	private static final Logger log = LoggerFactory.getLogger(WhatsappHelper.class);

	static final String JOGADOR = "JOGADOR";
	static final String STAFF = "STAFF";
	static final String EQUIPA = "EQUIPA";
	private static final List<String> TIPOS = List.of(JOGADOR, STAFF, EQUIPA);

	/** v3: contactos de envio (STAFF tambem e contacto). */
	static final String ATLETA = "ATLETA";
	static final String PAI = "PAI";
	static final String MAE = "MAE";

	static final String ENVIADO = "ENVIADO";
	static final String FALHOU = "FALHOU";
	static final String SEM_NUMERO = "SEM_NUMERO";
	static final String NUMERO_INVALIDO = "NUMERO_INVALIDO";
	static final String DUPLICADO = "DUPLICADO";
	static final String INATIVO = "INATIVO";
	static final String NAO_CONFIGURADO = "NAO_CONFIGURADO";

	private static final String PUBLICACAO = "PUBLICACAO";
	private static final String TESTE = "TESTE";

	private static final DateTimeFormatter DATA_HORA = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

	private final DBUtils dbUtils;
	private final WhatsappProperties props;
	private final TenantProperties tenantProperties;
	private final AutorizacaoHelper autorizacaoHelper;
	private final JogadorHelper jogadorHelper;
	private final StaffHelper staffHelper;
	private final ObjectMapper mapper = new ObjectMapper();
	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	/** D2: 1 thread, fila de 20 publicacoes; fila cheia = publicacao sem WhatsApp. */
	private final ThreadPoolExecutor executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS,
			new ArrayBlockingQueue<>(20), r -> {
				Thread t = new Thread(r, "whatsapp-envio");
				t.setDaemon(true);
				return t;
			}, new ThreadPoolExecutor.AbortPolicy());

	/**
	 * v3: contactos marcados (JOGADOR/EQUIPA: ATLETA, PAI, MAE por esta ordem; STAFF: {STAFF}).
	 * v3.1: excecoes = id do jogador -> contactos proprios nesta entrada EQUIPA (Map.of() fora de EQUIPA).
	 */
	private record Entrada(int id, String tipo, int idReferencia, Set<String> contactos, String alteradoPor,
			String dataAlteracao, Map<Integer, Set<String>> excecoes) {
	}

	private record Ref(String tipo, int id) {
	}

	/** v3: pais so no jogador; daFichaAtleta = staff ligado a jogador do tenant (usa os dados do jogador). */
	private record Ficha(String nome, String telemovel, boolean ativo, String paiNome, String paiTelemovel,
			String maeNome, String maeTelemovel, boolean daFichaAtleta, boolean editavel) {
	}

	private record Equipa(String nome, boolean epocaAtual) {
	}

	private record Candidato(Ref pessoa, String tipoEntrada, int idEntrada, Set<String> contactos) {
	}

	private record Resultado(String estado, String wamid, String erro) {
	}

	/** Dados lidos de uma vez: fichas por tipo, equipas e membros ativos das equipas. */
	private static final class Dados {
		final Map<Integer, Ficha> jogadores = new HashMap<>();
		final Map<Integer, Ficha> staff = new HashMap<>();
		final Map<Integer, Equipa> equipas = new HashMap<>();
		final Map<Integer, List<Ref>> membros = new HashMap<>();

		Ficha ficha(String parmTipo, Integer parmId) {
			if (parmId == null) {
				return null;
			}
			return (JOGADOR.equals(parmTipo) ? jogadores : STAFF.equals(parmTipo) ? staff : Map.<Integer, Ficha>of())
					.get(parmId);
		}
	}

	public WhatsappHelper(DBUtils dbUtils, WhatsappProperties props, TenantProperties tenantProperties,
			AutorizacaoHelper autorizacaoHelper, JogadorHelper jogadorHelper, StaffHelper staffHelper) {
		this.dbUtils = dbUtils;
		this.props = props;
		this.tenantProperties = tenantProperties;
		this.autorizacaoHelper = autorizacaoHelper;
		this.jogadorHelper = jogadorHelper;
		this.staffHelper = staffHelper;
	}

	@PostConstruct
	void avisaConfiguracao() {
		if (props.configurado()) {
			log.info("WhatsApp configurado (template {}, idioma {}).", props.getTemplate(), props.getIdioma());
		} else {
			// diz so o que falta, nunca os valores
			String token = props.getToken() == null ? "" : props.getToken().trim();
			String id = props.getPhoneNumberId() == null ? "" : props.getPhoneNumberId().trim();
			log.warn("WhatsApp sem credenciais: envio desativado. whatsapp.token {}; whatsapp.phone-number-id {}.",
					token.isEmpty() ? "VAZIO" : "preenchido (" + token.length() + " caracteres)",
					id.isEmpty() ? "VAZIO" : id.matches("\\d+") ? "preenchido" : "INVALIDO (tem de ter so digitos)");
		}
	}

	@PreDestroy
	void termina() {
		executor.shutdown();
	}

	// ==================== configuracao ====================

	String nameTenant(int parmTenant) {
		Map<String, Map<String, String>> tenants = tenantProperties.getTenant_id();
		Map<String, String> tenant = tenants == null ? null : tenants.get(String.valueOf(parmTenant));
		String name = tenant == null ? null : tenant.get("name");
		return name == null || name.trim().isEmpty() ? null : name.trim();
	}

	/** {{3}}: whatsapp.clube.<n>; vazio -> name do tenant em maiusculas (Q3). */
	String clube(int parmTenant) {
		String clube = props.getClube() == null ? null : props.getClube().get(String.valueOf(parmTenant));
		if (clube != null && !clube.trim().isEmpty()) {
			return clube.trim();
		}
		String name = nameTenant(parmTenant);
		return name == null ? "" : name.toUpperCase();
	}

	private boolean servidorConfigurado(int parmTenant) {
		return props.configurado() && nameTenant(parmTenant) != null;
	}

	public WhatsappConfigData getConfig(int parmTenant) {
		WhatsappConfigData config = new WhatsappConfigData();
		config.setServidorConfigurado(servidorConfigurado(parmTenant));
		config.setClube(clube(parmTenant));
		String name = nameTenant(parmTenant);
		config.setLink(name == null ? "" : "https://sm.com.pt/" + name);
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("select c.estado, c.data_alteracao, u.nome "
						+ "from whatsapp_config c left join utilizadores u on u.id = c.id_utilizador_alteracao "
						+ "where c.tenant_id = ?")) {
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					config.setAtivo("1".equals(rs.getString("estado")));
					config.setDataAlteracao(formata(rs.getTimestamp("data_alteracao")));
					config.setAlteradoPor(rs.getString("nome"));
				}
			}
		} catch (SQLException e) {
			throw erroBD("getConfig", e);
		}
		return config;
	}

	public WhatsappConfigData setAtivo(int parmTenant, boolean parmAtivo, int parmIdUtilizador) {
		String estado = parmAtivo ? "1" : "0";
		Connection conn = null;
		try {
			conn = dbUtils.getConnection();
			conn.setAutoCommit(false);
			try (PreparedStatement ps = conn.prepareStatement("insert into whatsapp_config (tenant_id, estado, "
					+ "data_alteracao, id_utilizador_alteracao) values (?, ?, now(), ?) on duplicate key update "
					+ "estado = values(estado), data_alteracao = now(), "
					+ "id_utilizador_alteracao = values(id_utilizador_alteracao)")) {
				ps.setInt(1, parmTenant);
				ps.setString(2, estado);
				ps.setInt(3, parmIdUtilizador);
				ps.executeUpdate();
			}
			try (PreparedStatement ps = conn.prepareStatement("insert into whatsapp_config_historico (tenant_id, "
					+ "estado, data, id_utilizador) values (?, ?, now(), ?)")) {
				ps.setInt(1, parmTenant);
				ps.setString(2, estado);
				ps.setInt(3, parmIdUtilizador);
				ps.executeUpdate();
			}
			conn.commit();
		} catch (SQLException e) {
			rollback(conn);
			throw erroBD("setAtivo", e);
		} finally {
			fecha(conn);
		}
		return getConfig(parmTenant);
	}

	// ==================== destinatarios ====================

	/** v3.1: ATLETA, PAI, MAE (por esta ordem) a partir das colunas contacto_*. */
	private static Set<String> contactos(ResultSet rs) throws SQLException {
		Set<String> contactos = new LinkedHashSet<>();
		if ("1".equals(rs.getString("contacto_atleta"))) {
			contactos.add(ATLETA);
		}
		if ("1".equals(rs.getString("contacto_pai"))) {
			contactos.add(PAI);
		}
		if ("1".equals(rs.getString("contacto_mae"))) {
			contactos.add(MAE);
		}
		return contactos;
	}

	private static List<Entrada> carregaEntradas(Connection conn, int parmTenant) throws SQLException {
		// v3.1 (D31-6): excecoes por atleta das entradas EQUIPA do tenant (tenant pelo join)
		Map<Integer, Map<Integer, Set<String>>> excecoes = new HashMap<>();
		try (PreparedStatement ps = conn.prepareStatement("select m.id_destinatario, m.id_jogador, m.contacto_atleta, "
				+ "m.contacto_pai, m.contacto_mae from whatsapp_destinatario_membro m "
				+ "inner join whatsapp_destinatario d on d.id = m.id_destinatario "
				+ "where d.tenant_id = ? and d.tipo = 'EQUIPA'")) {
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					excecoes.computeIfAbsent(rs.getInt("id_destinatario"), k -> new HashMap<>())
							.put(rs.getInt("id_jogador"), contactos(rs));
				}
			}
		}
		List<Entrada> entradas = new ArrayList<>();
		try (PreparedStatement ps = conn.prepareStatement("select d.id, d.tipo, d.id_referencia, d.contacto_atleta, "
				+ "d.contacto_pai, d.contacto_mae, d.data_alteracao, u.nome from whatsapp_destinatario d "
				+ "left join utilizadores u on u.id = d.id_utilizador_alteracao "
				+ "where d.tenant_id = ? order by field(d.tipo, 'JOGADOR', 'STAFF', 'EQUIPA'), d.id")) {
			ps.setInt(1, parmTenant);
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					String tipo = rs.getString("tipo");
					Set<String> contactos = STAFF.equals(tipo) ? new LinkedHashSet<>(Set.of(STAFF)) : contactos(rs);
					int id = rs.getInt("id");
					entradas.add(new Entrada(id, tipo, rs.getInt("id_referencia"), contactos, rs.getString("nome"),
							formata(rs.getTimestamp("data_alteracao")),
							EQUIPA.equals(tipo) ? excecoes.getOrDefault(id, Map.of()) : Map.of()));
				}
			}
		}
		return entradas;
	}

	/** v3.1 (D31-1): contactos efetivos de um membro de uma entrada EQUIPA (excecao do atleta ou os da equipa). */
	private static Set<String> contactosMembro(Entrada parmEntrada, Ref parmRef) {
		return JOGADOR.equals(parmRef.tipo())
				? parmEntrada.excecoes().getOrDefault(parmRef.id(), parmEntrada.contactos())
				: Set.of(STAFF);
	}

	/** v3: numero do contacto na ficha (ATLETA/STAFF: telemovel). */
	private static String numero(Ficha parmFicha, String parmContacto) {
		return PAI.equals(parmContacto) ? parmFicha.paiTelemovel()
				: MAE.equals(parmContacto) ? parmFicha.maeTelemovel() : parmFicha.telemovel();
	}

	/** v3 (R8, Q28): {{1}} do pai/mae = o nome deles se existir; senao o nome do atleta. */
	private static String nomeContacto(Ficha parmFicha, String parmContacto) {
		String nome = PAI.equals(parmContacto) ? parmFicha.paiNome()
				: MAE.equals(parmContacto) ? parmFicha.maeNome() : null;
		return nome != null && !nome.trim().isEmpty() ? nome.trim() : parmFicha.nome();
	}

	/** v3 (E3): unico sitio onde saem numeros completos; estado de cada numero calculado aqui (V3-7). */
	private static WhatsappFichaData fichaData(String parmTipo, int parmId, Ficha parmFicha) {
		WhatsappFichaData f = new WhatsappFichaData();
		f.setTipo(parmTipo);
		f.setId(parmId);
		f.setNome(parmFicha.nome());
		f.setInativo(!parmFicha.ativo());
		f.setEditavel(parmFicha.editavel());
		f.setDaFichaAtleta(parmFicha.daFichaAtleta());
		f.setTelemovel(parmFicha.telemovel());
		f.setEstadoTelemovel(WhatsappFormato.estado(parmFicha.telemovel()));
		if (JOGADOR.equals(parmTipo)) {
			f.setPaiNome(parmFicha.paiNome());
			f.setPaiTelemovel(parmFicha.paiTelemovel());
			f.setEstadoPaiTelemovel(WhatsappFormato.estado(parmFicha.paiTelemovel()));
			f.setMaeNome(parmFicha.maeNome());
			f.setMaeTelemovel(parmFicha.maeTelemovel());
			f.setEstadoMaeTelemovel(WhatsappFormato.estado(parmFicha.maeTelemovel()));
		}
		return f;
	}

	private static String marcadores(int parmN) {
		return String.join(",", Collections.nCopies(parmN, "?"));
	}

	private static String nome(String parmNome, String parmNomeCompleto) {
		return parmNome != null && !parmNome.trim().isEmpty() ? parmNome.trim() : parmNomeCompleto;
	}

	/** Q11: nome -> nome_completo; staff ligado com os dados do jogador (como ImportacaoHelper.carregaStaff). */
	private static void carregaFichas(Connection conn, int parmTenant, String parmTipo, Collection<Integer> parmIds,
			Map<Integer, Ficha> parmDestino) throws SQLException {
		if (parmIds.isEmpty()) {
			return;
		}
		boolean jogador = JOGADOR.equals(parmTipo);
		String sql = jogador
				? "select id, nome, nome_completo, telemovel, estado, pai_nome, pai_telemovel, mae_nome, mae_telemovel "
						+ "from jogador where tenant_id = ? and id in ("
				: "select s.id, s.nome, s.nome_completo, s.telemovel, s.estado, j.id as jid, j.nome as jnome, "
						+ "j.nome_completo as jnome_completo, j.telemovel as jtelemovel, j.estado as jestado from staff s "
						+ "left join jogador j on j.id = s.id_jogador and j.tenant_id = ? "
						+ "where s.tenant_id = ? and s.id in (";
		try (PreparedStatement ps = conn.prepareStatement(sql + marcadores(parmIds.size()) + ")")) {
			int i = 1;
			ps.setInt(i++, parmTenant);
			if (!jogador) {
				ps.setInt(i++, parmTenant);
			}
			for (Integer id : parmIds) {
				ps.setInt(i++, id);
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					if (jogador) {
						boolean ativo = "1".equals(rs.getString("estado"));
						parmDestino.put(rs.getInt("id"), new Ficha(nome(rs.getString("nome"), rs.getString("nome_completo")),
								rs.getString("telemovel"), ativo, rs.getString("pai_nome"), rs.getString("pai_telemovel"),
								rs.getString("mae_nome"), rs.getString("mae_telemovel"), false, ativo));
					} else {
						rs.getInt("jid");
						boolean ligado = !rs.wasNull();
						boolean ativo = rs.getInt("estado") == 1;
						// V3-8: staff ligado com o jogador inativo fica so de leitura
						boolean editavel = ativo && (!ligado || "1".equals(rs.getString("jestado")));
						parmDestino.put(rs.getInt("id"), new Ficha(ligado
								? nome(rs.getString("jnome"), rs.getString("jnome_completo"))
								: nome(rs.getString("nome"), rs.getString("nome_completo")),
								rs.getString(ligado ? "jtelemovel" : "telemovel"), ativo, null, null, null, null, ligado,
								editavel));
					}
				}
			}
		}
	}

	/** Equipas do tenant (pelo epoca.tenant_id) e os membros ativos (jogadores e depois staff, por id). */
	private static void carregaEquipas(Connection conn, int parmTenant, Collection<Integer> parmIds, Dados parmDados)
			throws SQLException {
		if (parmIds.isEmpty()) {
			return;
		}
		try (PreparedStatement ps = conn.prepareStatement("select ee.id, coalesce(nullif(ee.nome, ''), es.nome) as nome, "
				+ "ep.estado from escalao_epoca ee inner join epoca ep on ep.id = ee.id_epoca "
				+ "left join escalao es on es.id = ee.id_escalao where ep.tenant_id = ? and ee.id in ("
				+ marcadores(parmIds.size()) + ")")) {
			int i = 1;
			ps.setInt(i++, parmTenant);
			for (Integer id : parmIds) {
				ps.setInt(i++, id);
			}
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next()) {
					parmDados.equipas.put(rs.getInt("id"),
							new Equipa(rs.getString("nome"), "1".equals(rs.getString("estado"))));
				}
			}
		}
		if (parmDados.equipas.isEmpty()) {
			return;
		}
		Set<Integer> equipas = parmDados.equipas.keySet();
		String[][] consultas = {
				{ JOGADOR, "select eej.id_escalao_epoca as equipa, j.id from escalao_epoca_jogador eej "
						+ "inner join jogador j on j.id = eej.id_jogador where j.estado = '1' and j.tenant_id = ? "
						+ "and eej.id_escalao_epoca in (" },
				{ STAFF, "select ees.id_escalao_epoca as equipa, s.id from escalao_epoca_staff ees "
						+ "inner join staff s on s.id = ees.id_staff where s.estado = 1 and s.tenant_id = ? "
						+ "and ees.id_escalao_epoca in (" } };
		for (String[] consulta : consultas) {
			try (PreparedStatement ps = conn.prepareStatement(
					consulta[1] + marcadores(equipas.size()) + ") order by 2")) {
				int i = 1;
				ps.setInt(i++, parmTenant);
				for (Integer id : equipas) {
					ps.setInt(i++, id);
				}
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						parmDados.membros.computeIfAbsent(rs.getInt("equipa"), k -> new ArrayList<>())
								.add(new Ref(consulta[0], rs.getInt("id")));
					}
				}
			}
		}
	}

	/** Fichas e equipas pedidas, mais as fichas dos membros das equipas; tudo filtrado pelo tenant. */
	private static Dados carregaDados(Connection conn, int parmTenant, Collection<Ref> parmFichas,
			Collection<Integer> parmEquipas) throws SQLException {
		Dados dados = new Dados();
		carregaEquipas(conn, parmTenant, parmEquipas, dados);
		Set<Integer> jogadores = new LinkedHashSet<>();
		Set<Integer> staff = new LinkedHashSet<>();
		List<Ref> todas = new ArrayList<>(parmFichas);
		dados.membros.values().forEach(todas::addAll);
		for (Ref ref : todas) {
			(JOGADOR.equals(ref.tipo()) ? jogadores : staff).add(ref.id());
		}
		carregaFichas(conn, parmTenant, JOGADOR, jogadores, dados.jogadores);
		carregaFichas(conn, parmTenant, STAFF, staff, dados.staff);
		return dados;
	}

	private static Dados carregaDadosEntradas(Connection conn, int parmTenant, List<Entrada> parmEntradas)
			throws SQLException {
		List<Ref> fichas = new ArrayList<>();
		List<Integer> equipas = new ArrayList<>();
		for (Entrada e : parmEntradas) {
			if (EQUIPA.equals(e.tipo())) {
				equipas.add(e.idReferencia());
			} else {
				fichas.add(new Ref(e.tipo(), e.idReferencia()));
			}
		}
		return carregaDados(conn, parmTenant, fichas, equipas);
	}

	public List<WhatsappDestinatarioData> listaDestinatarios(int parmTenant) {
		List<WhatsappDestinatarioData> lista = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			List<Entrada> entradas = carregaEntradas(conn, parmTenant);
			Dados dados = carregaDadosEntradas(conn, parmTenant, entradas);
			for (Entrada e : entradas) {
				WhatsappDestinatarioData d = new WhatsappDestinatarioData();
				d.setId(e.id());
				d.setTipo(e.tipo());
				d.setIdReferencia(e.idReferencia());
				if (!STAFF.equals(e.tipo())) {
					d.setContactoAtleta(e.contactos().contains(ATLETA));
					d.setContactoPai(e.contactos().contains(PAI));
					d.setContactoMae(e.contactos().contains(MAE));
				}
				d.setAlteradoPor(e.alteradoPor());
				d.setDataAlteracao(e.dataAlteracao());
				if (EQUIPA.equals(e.tipo())) {
					Equipa equipa = dados.equipas.get(e.idReferencia());
					d.setRemovido(equipa == null);
					if (equipa != null) {
						d.setNome(equipa.nome());
						d.setEpocaAnterior(!equipa.epocaAtual());
						int membros = 0;
						int semNumero = 0;
						int contactosSemNumero = 0;
						for (Ref ref : dados.membros.getOrDefault(e.idReferencia(), List.of())) {
							Ficha ficha = dados.ficha(ref.tipo(), ref.id());
							if (ficha != null) {
								membros++;
								if (WhatsappFormato.normaliza(ficha.telemovel()) == null) {
									semNumero++;
								}
								// Q30: contactos selecionados sem numero valido (staff: o telemovel)
								for (String contacto : contactosMembro(e, ref)) {
									if (WhatsappFormato.normaliza(numero(ficha, contacto)) == null) {
										contactosSemNumero++;
									}
								}
							}
						}
						d.setMembros(membros);
						d.setMembrosSemNumero(semNumero);
						d.setContactosSemNumero(contactosSemNumero);
					}
				} else {
					Ficha ficha = dados.ficha(e.tipo(), e.idReferencia());
					d.setRemovido(ficha == null);
					if (ficha != null) {
						String numero = WhatsappFormato.normaliza(ficha.telemovel());
						d.setNome(ficha.nome());
						d.setNumeroValido(numero != null);
						d.setNumeroMascarado(WhatsappFormato.mascara(numero));
						d.setInativo(!ficha.ativo());
						d.setFicha(fichaData(e.tipo(), e.idReferencia(), ficha));
					}
				}
				lista.add(d);
			}
		} catch (SQLException e) {
			throw erroBD("listaDestinatarios", e);
		}
		lista.sort(Comparator.comparingInt((WhatsappDestinatarioData d) -> TIPOS.indexOf(d.getTipo()))
				.thenComparing(d -> d.getNome() == null ? "" : d.getNome(), String.CASE_INSENSITIVE_ORDER));
		return lista;
	}

	/** v3 (R18): {atleta, pai, mae} com null = falso; nenhuma marcada -> 400. */
	private static boolean[] opcoes(Boolean parmAtleta, Boolean parmPai, Boolean parmMae) {
		boolean[] opcoes = { Boolean.TRUE.equals(parmAtleta), Boolean.TRUE.equals(parmPai),
				Boolean.TRUE.equals(parmMae) };
		if (!opcoes[0] && !opcoes[1] && !opcoes[2]) {
			throw new PedidoInvalidoException("Escolha pelo menos um contacto: atleta, pai ou mãe.");
		}
		return opcoes;
	}

	private static String flag(boolean parmValor) {
		return parmValor ? "1" : "0";
	}

	/** v3: as tres opcoes ausentes (cliente v2) = so Atleta; em STAFF sao ignoradas. */
	public List<WhatsappDestinatarioData> adicionaDestinatario(Identidade parmIdentidade, String parmTipo,
			int parmIdReferencia, Boolean parmAtleta, Boolean parmPai, Boolean parmMae) {
		int tenant = parmIdentidade.getTenantId();
		if (parmTipo == null || !TIPOS.contains(parmTipo)) {
			throw new PedidoInvalidoException("Tipo de destinatário inválido.");
		}
		if (parmIdReferencia <= 0) {
			throw new PedidoInvalidoException("Destinatário inválido.");
		}
		boolean[] opcoes = STAFF.equals(parmTipo) || (parmAtleta == null && parmPai == null && parmMae == null)
				? new boolean[] { true, false, false }
				: opcoes(parmAtleta, parmPai, parmMae);
		if (!autorizacaoHelper.pertenceAoTenant(TipoRecurso.valueOf(parmTipo), parmIdReferencia, tenant)) {
			throw new AcessoNegadoException();
		}
		try (Connection conn = dbUtils.getConnection()) {
			if (EQUIPA.equals(parmTipo)) {
				Dados dados = carregaDados(conn, tenant, List.of(), List.of(parmIdReferencia));
				Equipa equipa = dados.equipas.get(parmIdReferencia);
				if (equipa == null) {
					throw new AcessoNegadoException();
				}
				if (!equipa.epocaAtual()) {
					throw new PedidoInvalidoException("A equipa não é da época atual.");
				}
			} else {
				Dados dados = carregaDados(conn, tenant, List.of(new Ref(parmTipo, parmIdReferencia)), List.of());
				Ficha ficha = dados.ficha(parmTipo, parmIdReferencia);
				if (ficha == null) {
					throw new AcessoNegadoException();
				}
				if (!ficha.ativo()) {
					throw new PedidoInvalidoException("A ficha está inativa.");
				}
			}
			try (PreparedStatement ps = conn.prepareStatement("insert into whatsapp_destinatario (tenant_id, tipo, "
					+ "id_referencia, datacriacao, id_utilizador_criacao, contacto_atleta, contacto_pai, contacto_mae) "
					+ "values (?, ?, ?, now(), ?, ?, ?, ?)")) {
				ps.setInt(1, tenant);
				ps.setString(2, parmTipo);
				ps.setInt(3, parmIdReferencia);
				ps.setInt(4, parmIdentidade.getIdUtilizador());
				ps.setString(5, flag(opcoes[0]));
				ps.setString(6, flag(opcoes[1]));
				ps.setString(7, flag(opcoes[2]));
				ps.executeUpdate();
			}
		} catch (SQLIntegrityConstraintViolationException e) {
			throw new ConflitoException("Já está na lista.");
		} catch (SQLException e) {
			throw erroBD("adicionaDestinatario", e);
		}
		return listaDestinatarios(tenant);
	}

	/** Id inexistente ou de outro tenant: nao apaga nada (idempotente). */
	public List<WhatsappDestinatarioData> removeDestinatario(int parmTenant, int parmId) {
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement(
						"delete from whatsapp_destinatario where id = ? and tenant_id = ?")) {
			ps.setInt(1, parmId);
			ps.setInt(2, parmTenant);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw erroBD("removeDestinatario", e);
		}
		return listaDestinatarios(parmTenant);
	}

	/** v3 A8 (R18, Q31): opcoes de uma entrada JOGADOR/EQUIPA do tenant; guarda quem e quando. */
	public List<WhatsappDestinatarioData> alteraContactos(Identidade parmIdentidade, int parmIdDestinatario,
			Boolean parmAtleta, Boolean parmPai, Boolean parmMae) {
		int tenant = parmIdentidade.getTenantId();
		boolean[] opcoes = opcoes(parmAtleta, parmPai, parmMae);
		int linhas;
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("update whatsapp_destinatario set contacto_atleta = ?, "
						+ "contacto_pai = ?, contacto_mae = ?, data_alteracao = now(), id_utilizador_alteracao = ? "
						+ "where id = ? and tenant_id = ? and tipo in ('JOGADOR', 'EQUIPA')")) {
			ps.setString(1, flag(opcoes[0]));
			ps.setString(2, flag(opcoes[1]));
			ps.setString(3, flag(opcoes[2]));
			ps.setInt(4, parmIdentidade.getIdUtilizador());
			ps.setInt(5, parmIdDestinatario);
			ps.setInt(6, tenant);
			linhas = ps.executeUpdate();
		} catch (SQLException e) {
			throw erroBD("alteraContactos", e);
		}
		if (linhas == 0) {
			throw new PedidoInvalidoException("Destinatário inválido.");
		}
		return listaDestinatarios(tenant);
	}

	/** v3 A9 (E4): membros ativos de uma entrada EQUIPA do tenant (jogadores e depois staff, por nome). */
	public List<WhatsappFichaData> membrosEquipa(int parmTenant, int parmIdDestinatario) {
		List<WhatsappFichaData> lista = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			Entrada entrada = carregaEntradas(conn, parmTenant).stream()
					.filter(x -> x.id() == parmIdDestinatario && EQUIPA.equals(x.tipo())).findFirst().orElse(null);
			if (entrada == null) {
				throw new PedidoInvalidoException("Destinatário inválido.");
			}
			int idEquipa = entrada.idReferencia();
			Dados dados = carregaDados(conn, parmTenant, List.of(), List.of(idEquipa));
			for (Ref ref : dados.membros.getOrDefault(idEquipa, List.of())) {
				Ficha ficha = dados.ficha(ref.tipo(), ref.id());
				if (ficha != null) {
					WhatsappFichaData f = fichaData(ref.tipo(), ref.id(), ficha);
					if (JOGADOR.equals(ref.tipo())) {
						// v3.1: opcoes efetivas deste atleta nesta equipa
						Set<String> contactos = contactosMembro(entrada, ref);
						f.setContactoAtleta(contactos.contains(ATLETA));
						f.setContactoPai(contactos.contains(PAI));
						f.setContactoMae(contactos.contains(MAE));
						f.setEscolhaPropria(entrada.excecoes().containsKey(ref.id()));
					}
					lista.add(f);
				}
			}
		} catch (SQLException e) {
			throw erroBD("membrosEquipa", e);
		}
		lista.sort(Comparator.comparingInt((WhatsappFichaData f) -> TIPOS.indexOf(f.getTipo()))
				.thenComparing(f -> f.getNome() == null ? "" : f.getNome(), String.CASE_INSENSITIVE_ORDER));
		return lista;
	}

	/** v3.1 A11 (D31-1, D31-3): escolha propria de um membro jogador ativo de uma entrada EQUIPA do tenant. */
	public List<WhatsappFichaData> alteraContactosMembro(Identidade parmIdentidade, int parmIdDestinatario,
			int parmIdJogador, Boolean parmAtleta, Boolean parmPai, Boolean parmMae) {
		int tenant = parmIdentidade.getTenantId();
		if (parmIdJogador <= 0) {
			throw new PedidoInvalidoException("Atleta inválido.");
		}
		boolean[] opcoes = opcoes(parmAtleta, parmPai, parmMae);
		try (Connection conn = dbUtils.getConnection()) {
			Integer idEquipa = null;
			try (PreparedStatement ps = conn.prepareStatement("select id_referencia from whatsapp_destinatario "
					+ "where id = ? and tenant_id = ? and tipo = 'EQUIPA'")) {
				ps.setInt(1, parmIdDestinatario);
				ps.setInt(2, tenant);
				try (ResultSet rs = ps.executeQuery()) {
					if (rs.next()) {
						idEquipa = rs.getInt("id_referencia");
					}
				}
			}
			if (idEquipa == null) {
				throw new PedidoInvalidoException("Destinatário inválido.");
			}
			// equipa e jogador filtrados pelo tenant: cobre equipa removida, outro tenant, inativo e staff
			Dados dados = carregaDados(conn, tenant, List.of(), List.of(idEquipa));
			if (!dados.membros.getOrDefault(idEquipa, List.of()).contains(new Ref(JOGADOR, parmIdJogador))) {
				throw new PedidoInvalidoException("O atleta não é membro ativo desta equipa.");
			}
			try (PreparedStatement ps = conn.prepareStatement("insert into whatsapp_destinatario_membro "
					+ "(id_destinatario, id_jogador, contacto_atleta, contacto_pai, contacto_mae, data_alteracao, "
					+ "id_utilizador_alteracao) values (?, ?, ?, ?, ?, now(), ?) on duplicate key update "
					+ "contacto_atleta = values(contacto_atleta), contacto_pai = values(contacto_pai), "
					+ "contacto_mae = values(contacto_mae), data_alteracao = now(), "
					+ "id_utilizador_alteracao = values(id_utilizador_alteracao)")) {
				ps.setInt(1, parmIdDestinatario);
				ps.setInt(2, parmIdJogador);
				ps.setString(3, flag(opcoes[0]));
				ps.setString(4, flag(opcoes[1]));
				ps.setString(5, flag(opcoes[2]));
				ps.setInt(6, parmIdentidade.getIdUtilizador());
				ps.executeUpdate();
			}
		} catch (SQLIntegrityConstraintViolationException e) {
			// entrada removida entre a validacao e o insert
			throw new PedidoInvalidoException("Destinatário inválido.");
		} catch (SQLException e) {
			throw erroBD("alteraContactosMembro", e);
		}
		return membrosEquipa(tenant, parmIdDestinatario);
	}

	/** v3.1 A12 ("Seguir a equipa"): apaga a excecao; idempotente; nao exige que o atleta ainda seja membro. */
	public List<WhatsappFichaData> removeContactosMembro(int parmTenant, int parmIdDestinatario, int parmIdJogador) {
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("delete m from whatsapp_destinatario_membro m "
						+ "inner join whatsapp_destinatario d on d.id = m.id_destinatario "
						+ "where m.id_destinatario = ? and m.id_jogador = ? and d.tenant_id = ? and d.tipo = 'EQUIPA'")) {
			ps.setInt(1, parmIdDestinatario);
			ps.setInt(2, parmIdJogador);
			ps.setInt(3, parmTenant);
			ps.executeUpdate();
		} catch (SQLException e) {
			throw erroBD("removeContactosMembro", e);
		}
		return membrosEquipa(parmTenant, parmIdDestinatario);
	}

	/**
	 * v3 A10 (R17, E5): edita telemovel/pai_telemovel/mae_telemovel (jogador) ou o telemovel do staff (o do jogador
	 * ligado, se for do tenant). Grava 9 digitos ou vazio, so o que muda, com historico na mesma transacao. Nunca
	 * regista nem devolve valores em logs/mensagens de erro.
	 */
	public WhatsappFichaData editaTelemovel(Identidade parmIdentidade, PedidoWhatsappTelemovelData parmPedido) {
		int tenant = parmIdentidade.getTenantId();
		String tipo = parmPedido.getTipo();
		int id = parmPedido.getId();
		if (!JOGADOR.equals(tipo) && !STAFF.equals(tipo)) {
			throw new PedidoInvalidoException("Tipo de ficha inválido.");
		}
		if (id <= 0) {
			throw new PedidoInvalidoException("Ficha inválida.");
		}
		if (parmPedido.getTelemovel() == null && parmPedido.getPaiTelemovel() == null
				&& parmPedido.getMaeTelemovel() == null) {
			throw new PedidoInvalidoException("Indique pelo menos um número.");
		}
		if (STAFF.equals(tipo) && (parmPedido.getPaiTelemovel() != null || parmPedido.getMaeTelemovel() != null)) {
			throw new PedidoInvalidoException("O staff só tem o telemóvel.");
		}
		// lista fixa de colunas e rotulos (nunca nomes vindos do pedido); valor null = campo nao enviado
		CampoImportacao[] campos = { CampoImportacao.TELEMOVEL, CampoImportacao.PAI_TELEMOVEL,
				CampoImportacao.MAE_TELEMOVEL };
		String[] escritos = { parmPedido.getTelemovel(), parmPedido.getPaiTelemovel(), parmPedido.getMaeTelemovel() };
		String[] novos = new String[3];
		for (int k = 0; k < 3; k++) {
			if (escritos[k] != null) {
				novos[k] = WhatsappFormato.paraGravar(escritos[k]);
				if (novos[k] == null) {
					throw new PedidoInvalidoException(
							"Número inválido: use um telemóvel português de 9 dígitos começado por 9, ou deixe vazio.");
				}
			}
		}
		List<String> alterados = new ArrayList<>();
		Connection conn = null;
		try {
			conn = dbUtils.getConnection();
			conn.setAutoCommit(false);
			String[] antigos = new String[3];
			String tabela;
			int idAlvo;
			if (JOGADOR.equals(tipo)) {
				try (PreparedStatement ps = conn.prepareStatement("select estado, telemovel, pai_telemovel, "
						+ "mae_telemovel from jogador where id = ? and tenant_id = ? for update")) {
					ps.setInt(1, id);
					ps.setInt(2, tenant);
					try (ResultSet rs = ps.executeQuery()) {
						if (!rs.next()) {
							throw new AcessoNegadoException();
						}
						if (!"1".equals(rs.getString("estado"))) {
							throw new PedidoInvalidoException("A ficha está inativa.");
						}
						antigos[0] = rs.getString("telemovel");
						antigos[1] = rs.getString("pai_telemovel");
						antigos[2] = rs.getString("mae_telemovel");
					}
				}
				tabela = "jogador";
				idAlvo = id;
			} else {
				try (PreparedStatement ps = conn.prepareStatement("select s.estado, s.telemovel, j.id as jid, "
						+ "j.estado as jestado, j.telemovel as jtelemovel from staff s "
						+ "left join jogador j on j.id = s.id_jogador and j.tenant_id = ? "
						+ "where s.id = ? and s.tenant_id = ? for update")) {
					ps.setInt(1, tenant);
					ps.setInt(2, id);
					ps.setInt(3, tenant);
					try (ResultSet rs = ps.executeQuery()) {
						if (!rs.next()) {
							throw new AcessoNegadoException();
						}
						if (rs.getInt("estado") != 1) {
							throw new PedidoInvalidoException("A ficha está inativa.");
						}
						int jid = rs.getInt("jid");
						if (rs.wasNull()) {
							tabela = "staff"; // caso 12: jogador ligado nao e do tenant (ou nao ha)
							idAlvo = id;
							antigos[0] = rs.getString("telemovel");
						} else {
							if (!"1".equals(rs.getString("jestado"))) {
								throw new PedidoInvalidoException("A ficha está inativa.");
							}
							tabela = "jogador"; // Q25: o numero usado e o da ficha do atleta
							idAlvo = jid;
							antigos[0] = rs.getString("jtelemovel");
						}
					}
				}
			}
			List<Integer> mudar = new ArrayList<>();
			for (int k = 0; k < 3; k++) {
				if (novos[k] != null && !WhatsappFormato.igual(antigos[k], novos[k])) {
					mudar.add(k);
				}
			}
			if (!mudar.isEmpty()) {
				List<String> sets = new ArrayList<>();
				for (int k : mudar) {
					sets.add(campos[k].getColuna() + " = ?");
				}
				try (PreparedStatement ps = conn.prepareStatement("update " + tabela + " set "
						+ String.join(", ", sets) + " where id = ? and tenant_id = ?")) {
					int i = 1;
					for (int k : mudar) {
						ps.setString(i++, novos[k]);
					}
					ps.setInt(i++, idAlvo);
					ps.setInt(i, tenant);
					ps.executeUpdate();
				}
				for (int k : mudar) {
					String antigo = antigos[k] == null ? "" : antigos[k];
					if ("jogador".equals(tabela)) {
						jogadorHelper.registaHistorico(parmIdentidade.getIdUtilizador(), idAlvo, conn,
								campos[k].getRotulo(), antigo, novos[k]);
					} else {
						staffHelper.registaHistoricoStaff(parmIdentidade.getIdUtilizador(), idAlvo, conn,
								campos[k].getRotulo(), antigo, novos[k]);
					}
					alterados.add(campos[k].getColuna());
				}
			}
			conn.commit();
		} catch (SQLException e) {
			rollback(conn);
			// so classe e SQLState: a mensagem do driver pode citar o valor
			log.error("WhatsappHelper | editaTelemovel | tenant:{} tipo:{} id:{} Erro de BD: {} {}", tenant, tipo, id,
					e.getClass().getSimpleName(), e.getSQLState());
			throw new IllegalStateException("Erro de base de dados.");
		} catch (RuntimeException e) {
			rollback(conn);
			throw e;
		} finally {
			fecha(conn);
		}
		log.info("WhatsappHelper | editaTelemovel | tenant:{} utilizador:{} tipo:{} id:{} campos:{}", tenant,
				parmIdentidade.getIdUtilizador(), tipo, id, alterados);
		try (Connection conn2 = dbUtils.getConnection()) {
			Dados dados = carregaDados(conn2, tenant, List.of(new Ref(tipo, id)), List.of());
			Ficha ficha = dados.ficha(tipo, id);
			if (ficha == null) {
				throw new AcessoNegadoException();
			}
			return fichaData(tipo, id, ficha);
		} catch (SQLException e) {
			throw erroBD("editaTelemovel", e);
		}
	}

	// ==================== registo ====================

	/** Ultimos 200 envios do tenant; nomes por consulta ao tenant (D11); sem o wamid. */
	public List<WhatsappEnvioData> listaEnvios(int parmTenant) {
		List<WhatsappEnvioData> lista = new ArrayList<>();
		List<Integer> idsEntrada = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			try (PreparedStatement ps = conn.prepareStatement("select e.id, e.data_envio, e.origem, e.id_micro_ciclo, "
					+ "m.data_inicio, e.tipo_pessoa, e.id_pessoa, e.tipo_entrada, e.id_entrada, e.numero_mascarado, "
					+ "e.estado, e.erro, e.contacto, u.nome as utilizador from whatsapp_envio e "
					+ "left join micro_ciclo m on m.id = e.id_micro_ciclo and m.tenant_id = e.tenant_id "
					+ "left join utilizadores u on u.id = e.id_utilizador "
					+ "where e.tenant_id = ? order by e.data_envio desc, e.id desc limit 200")) {
				ps.setInt(1, parmTenant);
				try (ResultSet rs = ps.executeQuery()) {
					while (rs.next()) {
						WhatsappEnvioData d = new WhatsappEnvioData();
						d.setId(rs.getInt("id"));
						d.setDataEnvio(formata(rs.getTimestamp("data_envio")));
						d.setOrigem(rs.getString("origem"));
						d.setIdMicroCiclo(inteiro(rs, "id_micro_ciclo"));
						Integer inicio = inteiro(rs, "data_inicio");
						d.setSemana(inicio == null ? null : WhatsappFormato.semana(inicio));
						d.setTipoPessoa(rs.getString("tipo_pessoa"));
						d.setIdPessoa(inteiro(rs, "id_pessoa"));
						d.setTipoEntrada(rs.getString("tipo_entrada"));
						idsEntrada.add(inteiro(rs, "id_entrada"));
						d.setNumeroMascarado(rs.getString("numero_mascarado"));
						d.setEstado(rs.getString("estado"));
						d.setErro(rs.getString("erro"));
						d.setUtilizador(rs.getString("utilizador"));
						String contacto = rs.getString("contacto");
						// E2: linhas anteriores a V25 sem contacto; o teste (sem tipo_pessoa) fica null
						if (contacto == null && d.getTipoPessoa() != null) {
							contacto = JOGADOR.equals(d.getTipoPessoa()) ? ATLETA : STAFF;
						}
						d.setContacto(contacto);
						lista.add(d);
					}
				}
			}
			Set<Ref> fichas = new HashSet<>();
			Set<Integer> equipas = new HashSet<>();
			for (int k = 0; k < lista.size(); k++) {
				WhatsappEnvioData d = lista.get(k);
				Integer id = idsEntrada.get(k);
				if (d.getTipoPessoa() != null && d.getIdPessoa() != null) {
					fichas.add(new Ref(d.getTipoPessoa(), d.getIdPessoa()));
				}
				if (d.getTipoEntrada() != null && id != null) {
					if (EQUIPA.equals(d.getTipoEntrada())) {
						equipas.add(id);
					} else {
						fichas.add(new Ref(d.getTipoEntrada(), id));
					}
				}
			}
			Dados dados = carregaDados(conn, parmTenant, fichas, equipas);
			for (int k = 0; k < lista.size(); k++) {
				WhatsappEnvioData d = lista.get(k);
				Integer id = idsEntrada.get(k);
				Ficha pessoa = dados.ficha(d.getTipoPessoa(), d.getIdPessoa());
				d.setNome(pessoa == null ? null : pessoa.nome());
				String nomeEntrada = null;
				if (d.getTipoEntrada() != null && id != null) {
					if (EQUIPA.equals(d.getTipoEntrada())) {
						Equipa equipa = dados.equipas.get(id);
						nomeEntrada = equipa == null ? null : equipa.nome();
					} else {
						Ficha ficha = dados.ficha(d.getTipoEntrada(), id);
						nomeEntrada = ficha == null ? null : ficha.nome();
					}
				}
				d.setNomeEntrada(nomeEntrada);
			}
		} catch (SQLException e) {
			throw erroBD("listaEnvios", e);
		}
		return lista;
	}

	/** Uma linha por tentativa, em autocommit; devolve o id (0 em erro de BD, que so fica no log). */
	private int regista(int parmTenant, WhatsappEnvioData parmLinha, Integer parmIdEntrada, String parmWamid,
			int parmIdUtilizador, LocalDateTime parmQuando) {
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement("insert into whatsapp_envio (tenant_id, origem, "
						+ "id_micro_ciclo, tipo_pessoa, id_pessoa, tipo_entrada, id_entrada, numero_mascarado, estado, "
						+ "wamid, erro, id_utilizador, data_envio, contacto) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
						Statement.RETURN_GENERATED_KEYS)) {
			ps.setInt(1, parmTenant);
			ps.setString(2, parmLinha.getOrigem());
			ps.setObject(3, parmLinha.getIdMicroCiclo());
			ps.setString(4, parmLinha.getTipoPessoa());
			ps.setObject(5, parmLinha.getIdPessoa());
			ps.setString(6, parmLinha.getTipoEntrada());
			ps.setObject(7, parmIdEntrada);
			ps.setString(8, parmLinha.getNumeroMascarado());
			ps.setString(9, parmLinha.getEstado());
			ps.setString(10, parmWamid != null && parmWamid.length() > 128 ? parmWamid.substring(0, 128) : parmWamid);
			ps.setString(11, parmLinha.getErro());
			ps.setInt(12, parmIdUtilizador);
			ps.setTimestamp(13, Timestamp.valueOf(parmQuando));
			ps.setString(14, parmLinha.getContacto());
			ps.executeUpdate();
			try (ResultSet rs = ps.getGeneratedKeys()) {
				return rs.next() ? rs.getInt(1) : 0;
			}
		} catch (SQLException e) {
			log.error("WhatsappHelper | regista | tenant:{} estado:{} Erro de BD: {} {}", parmTenant,
					parmLinha.getEstado(), e.getClass().getSimpleName(), e.getSQLState());
			return 0;
		}
	}

	// ==================== envio (Meta) ====================

	/** Formato do pedido e da resposta da Meta nao verificado (desenho §11). */
	private Resultado envia(String parmNumero351, String parmNome, String parmSemana, String parmClube,
			String parmSufixo) {
		String phoneNumberId = props.getPhoneNumberId().trim();
		try {
			ObjectNode corpo = mapper.createObjectNode();
			corpo.put("messaging_product", "whatsapp");
			corpo.put("to", parmNumero351);
			corpo.put("type", "template");
			ObjectNode template = corpo.putObject("template");
			template.put("name", props.getTemplate().trim());
			template.putObject("language").put("code", props.getIdioma().trim());
			ArrayNode componentes = template.putArray("components");
			ObjectNode body = componentes.addObject();
			body.put("type", "body");
			ArrayNode parametros = body.putArray("parameters");
			for (String texto : new String[] { parmNome, parmSemana, parmClube }) {
				parametros.addObject().put("type", "text").put("text", WhatsappFormato.limpaParametro(texto));
			}
			if (props.isBotaoUrl()) {
				ObjectNode botao = componentes.addObject();
				botao.put("type", "button");
				botao.put("sub_type", "url");
				botao.put("index", "0");
				botao.putArray("parameters").addObject().put("type", "text")
						.put("text", WhatsappFormato.limpaParametro(parmSufixo));
			}
			String base = props.getApiUrl().trim().replaceAll("/+$", "");
			HttpRequest pedido = HttpRequest.newBuilder(URI.create(base + "/" + phoneNumberId + "/messages"))
					.timeout(Duration.ofSeconds(10)).header("Authorization", "Bearer " + props.getToken().trim())
					.header("Content-Type", "application/json")
					.POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(corpo))).build();
			HttpResponse<String> resposta = http.send(pedido, HttpResponse.BodyHandlers.ofString());
			JsonNode json = leJson(resposta.body());
			if (resposta.statusCode() / 100 == 2) {
				String wamid = json == null ? null : json.path("messages").path(0).path("id").asText(null);
				return wamid == null || wamid.isEmpty() ? new Resultado(FALHOU, null, "Resposta da Meta sem id")
						: new Resultado(ENVIADO, wamid, null);
			}
			JsonNode erro = json == null ? null : json.path("error");
			String texto = erro == null || erro.isMissingNode()
					? "HTTP " + resposta.statusCode()
					: erro.path("code").asText("") + ": " + erro.path("message").asText("");
			return new Resultado(FALHOU, null, WhatsappFormato.saneiaErro(texto, phoneNumberId));
		} catch (HttpTimeoutException e) {
			return new Resultado(FALHOU, null, "Sem resposta da Meta (tempo limite)");
		} catch (IOException e) {
			return new Resultado(FALHOU, null, "Erro de ligação à Meta");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return new Resultado(FALHOU, null, "Envio interrompido");
		} catch (IllegalArgumentException e) {
			// URL da API mal formada na configuracao (nao se regista a URL)
			return new Resultado(FALHOU, null, "Configuração da API inválida");
		}
	}

	private JsonNode leJson(String parmCorpo) {
		try {
			return parmCorpo == null || parmCorpo.isEmpty() ? null : mapper.readTree(parmCorpo);
		} catch (IOException e) {
			return null;
		}
	}

	// ==================== teste (sincrono, R12) ====================

	public WhatsappEnvioData enviaTeste(Identidade parmIdentidade, String parmNumero) {
		String numero = WhatsappFormato.vazio(parmNumero) ? null : WhatsappFormato.normaliza(parmNumero);
		if (numero == null) {
			throw new PedidoInvalidoException(
					"Número inválido: use um telemóvel português de 9 dígitos começado por 9.");
		}
		int tenant = parmIdentidade.getTenantId();
		String nomeUtilizador = null;
		try (Connection conn = dbUtils.getConnection();
				PreparedStatement ps = conn.prepareStatement(
						"select nome from utilizadores where id = ? and tenant_id = ?")) {
			ps.setInt(1, parmIdentidade.getIdUtilizador());
			ps.setInt(2, tenant);
			try (ResultSet rs = ps.executeQuery()) {
				if (rs.next()) {
					nomeUtilizador = rs.getString("nome");
				}
			}
		} catch (SQLException e) {
			throw erroBD("enviaTeste", e);
		}
		Resultado resultado = servidorConfigurado(tenant)
				? envia(numero, nomeUtilizador, WhatsappFormato.semana(WhatsappFormato.segundaAtual()), clube(tenant),
						nameTenant(tenant))
				: new Resultado(NAO_CONFIGURADO, null, null);
		LocalDateTime quando = LocalDateTime.now();
		WhatsappEnvioData linha = new WhatsappEnvioData();
		linha.setOrigem(TESTE);
		linha.setNumeroMascarado(WhatsappFormato.mascara(numero));
		linha.setEstado(resultado.estado());
		linha.setErro(resultado.erro());
		linha.setId(regista(tenant, linha, null, resultado.wamid(), parmIdentidade.getIdUtilizador(), quando));
		linha.setDataEnvio(quando.format(DATA_HORA));
		linha.setUtilizador(nomeUtilizador);
		return linha;
	}

	// ==================== publicacao (assincrona, R5-R10) ====================

	/** So agenda; nunca lanca nem toca na BD ou na rede na thread do pedido (D3). */
	public void notificaPublicacao(int parmTenant, int parmIdMicroCiclo, int parmDataInicio,
			Set<Integer> parmEquipasComSessoes, int parmIdUtilizador) {
		Set<Integer> equipas = Set.copyOf(parmEquipasComSessoes);
		try {
			executor.execute(() -> processaPublicacao(parmTenant, parmIdMicroCiclo, parmDataInicio, equipas,
					parmIdUtilizador));
		} catch (RejectedExecutionException e) {
			log.warn("WhatsappHelper | notificaPublicacao | tenant:{} microCiclo:{} fila cheia, publicacao sem WhatsApp",
					parmTenant, parmIdMicroCiclo);
		}
	}

	/** Candidatos da publicacao: entradas diretas sempre; Equipa so com sessoes (membros com os seus contactos). */
	private static List<Candidato> candidatosPublicacao(List<Entrada> parmEntradas, Dados parmDados,
			Set<Integer> parmEquipasComSessoes) {
		List<Candidato> candidatos = new ArrayList<>();
		for (Entrada e : parmEntradas) {
			if (!EQUIPA.equals(e.tipo())) {
				candidatos.add(new Candidato(new Ref(e.tipo(), e.idReferencia()), e.tipo(), e.idReferencia(),
						e.contactos()));
			} else if (parmEquipasComSessoes.contains(e.idReferencia())) {
				for (Ref ref : parmDados.membros.getOrDefault(e.idReferencia(), List.of())) {
					candidatos.add(new Candidato(ref, EQUIPA, e.idReferencia(), contactosMembro(e, ref)));
				}
			}
		}
		return candidatos;
	}

	// ==================== destinos para a WAHA (whatsapp-waha-notificacoes B3) ====================
	// Mover para a WAHA antes de remover o codigo da Meta (P5). Nao le whatsapp_config nem as credenciais.

	/** Um contacto a avaliar: nome = {nome} (pai/mae ou atleta), atleta = nome da ficha, numero como esta na ficha. */
	public record Destino(String tipoPessoa, int idPessoa, String tipoEntrada, int idEntrada, String contacto,
			String nome, String atleta, String numeroGuardado, boolean inativo) {
	}

	/**
	 * Destinos pela regra da Meta (D17). Com parmEquipasPublicacao: a publicacao (entradas diretas, incluindo staff, e
	 * Equipa com sessoes). Sem: so os jogadores de parmAtletas cobertos pela lista (entrada Jogador ou membro ativo de
	 * qualquer Equipa), com a uniao dos contactos; staff nunca. Uma linha inativa por ficha; (ficha, contacto) uma vez.
	 */
	public List<Destino> destinos(Connection conn, int parmTenant, Set<Integer> parmEquipasPublicacao,
			Set<Integer> parmAtletas) throws SQLException {
		List<Entrada> entradas = carregaEntradas(conn, parmTenant);
		Dados dados = carregaDadosEntradas(conn, parmTenant, entradas);
		List<Candidato> candidatos;
		if (parmEquipasPublicacao != null) {
			candidatos = candidatosPublicacao(entradas, dados, parmEquipasPublicacao);
		} else {
			candidatos = new ArrayList<>();
			for (Entrada e : entradas) {
				if (JOGADOR.equals(e.tipo()) && parmAtletas.contains(e.idReferencia())) {
					candidatos.add(new Candidato(new Ref(JOGADOR, e.idReferencia()), JOGADOR, e.idReferencia(),
							e.contactos()));
				} else if (EQUIPA.equals(e.tipo())) {
					for (Ref ref : dados.membros.getOrDefault(e.idReferencia(), List.of())) {
						if (JOGADOR.equals(ref.tipo()) && parmAtletas.contains(ref.id())) {
							candidatos.add(new Candidato(ref, EQUIPA, e.idReferencia(), contactosMembro(e, ref)));
						}
					}
				}
			}
		}
		List<Destino> destinos = new ArrayList<>();
		Set<String> vistas = new HashSet<>();
		Set<Ref> inativas = new HashSet<>();
		for (Candidato c : candidatos) {
			Ficha ficha = dados.ficha(c.pessoa().tipo(), c.pessoa().id());
			if (ficha == null || c.contactos().isEmpty()) {
				continue;
			}
			if (!ficha.ativo()) {
				if (inativas.add(c.pessoa())) {
					String contacto = c.contactos().iterator().next();
					destinos.add(new Destino(c.pessoa().tipo(), c.pessoa().id(), c.tipoEntrada(), c.idEntrada(),
							contacto, nomeContacto(ficha, contacto), ficha.nome(), numero(ficha, contacto), true));
				}
				continue;
			}
			for (String contacto : c.contactos()) {
				if (vistas.add(c.pessoa().tipo() + ":" + c.pessoa().id() + ":" + contacto)) {
					destinos.add(new Destino(c.pessoa().tipo(), c.pessoa().id(), c.tipoEntrada(), c.idEntrada(),
							contacto, nomeContacto(ficha, contacto), ficha.nome(), numero(ficha, contacto), false));
				}
			}
		}
		return destinos;
	}

	private void processaPublicacao(int parmTenant, int parmIdMicroCiclo, int parmDataInicio,
			Set<Integer> parmEquipasComSessoes, int parmIdUtilizador) {
		try {
			List<Candidato> candidatos = new ArrayList<>();
			Dados dados;
			try (Connection conn = dbUtils.getConnection()) {
				try (PreparedStatement ps = conn.prepareStatement(
						"select estado from whatsapp_config where tenant_id = ?")) {
					ps.setInt(1, parmTenant);
					try (ResultSet rs = ps.executeQuery()) {
						if (!rs.next() || !"1".equals(rs.getString("estado"))) {
							return; // Q19: desligado, sem registo
						}
					}
				}
				List<Entrada> entradas = carregaEntradas(conn, parmTenant);
				dados = carregaDadosEntradas(conn, parmTenant, entradas);
				candidatos.addAll(candidatosPublicacao(entradas, dados, parmEquipasComSessoes));
			}
			boolean configurado = servidorConfigurado(parmTenant);
			String semana = WhatsappFormato.semana(parmDataInicio);
			String clube = clube(parmTenant);
			String sufixo = nameTenant(parmTenant);
			// V3-1: (ficha, contacto) avaliado uma vez = uniao das opcoes de todas as entradas
			Set<String> vistas = new HashSet<>();
			Set<Ref> inativas = new HashSet<>();
			Set<String> numeros = new HashSet<>();
			Map<String, Integer> estados = new TreeMap<>();
			int naoEncontradas = 0;
			for (Candidato c : candidatos) {
				Ficha ficha = dados.ficha(c.pessoa().tipo(), c.pessoa().id());
				if (ficha == null) {
					naoEncontradas++;
					continue;
				}
				if (!ficha.ativo()) {
					// V3-2: uma so linha INATIVO por ficha, com o primeiro contacto da entrada
					if (inativas.add(c.pessoa()) && !c.contactos().isEmpty()) {
						String contacto = c.contactos().iterator().next();
						registaPublicacao(parmTenant, parmIdMicroCiclo, c, contacto,
								WhatsappFormato.normaliza(numero(ficha, contacto)), new Resultado(INATIVO, null, null),
								parmIdUtilizador);
						estados.merge(INATIVO, 1, Integer::sum);
					}
					continue;
				}
				for (String contacto : c.contactos()) {
					if (!vistas.add(c.pessoa().tipo() + ":" + c.pessoa().id() + ":" + contacto)) {
						continue;
					}
					String guardado = numero(ficha, contacto);
					String numero = WhatsappFormato.normaliza(guardado);
					Resultado resultado;
					if (WhatsappFormato.vazio(guardado)) {
						resultado = new Resultado(SEM_NUMERO, null, null);
					} else if (numero == null) {
						resultado = new Resultado(NUMERO_INVALIDO, null, null);
					} else if (!numeros.add(numero)) {
						resultado = new Resultado(DUPLICADO, null, null);
					} else if (!configurado) {
						resultado = new Resultado(NAO_CONFIGURADO, null, null);
					} else {
						resultado = envia(numero, nomeContacto(ficha, contacto), semana, clube, sufixo);
					}
					registaPublicacao(parmTenant, parmIdMicroCiclo, c, contacto, numero, resultado, parmIdUtilizador);
					estados.merge(resultado.estado(), 1, Integer::sum);
				}
			}
			log.info("WhatsappHelper | publicacao | tenant:{} microCiclo:{} estados:{} naoEncontradas:{}", parmTenant,
					parmIdMicroCiclo, estados, naoEncontradas);
		} catch (Exception e) {
			log.error("WhatsappHelper | publicacao | tenant:{} microCiclo:{} Erro: {}", parmTenant, parmIdMicroCiclo,
					e.getClass().getSimpleName());
		}
	}

	/** Uma linha da publicacao; o numero so mascarado. */
	private void registaPublicacao(int parmTenant, int parmIdMicroCiclo, Candidato parmCandidato, String parmContacto,
			String parmNumero, Resultado parmResultado, int parmIdUtilizador) {
		WhatsappEnvioData linha = new WhatsappEnvioData();
		linha.setOrigem(PUBLICACAO);
		linha.setIdMicroCiclo(parmIdMicroCiclo);
		linha.setTipoPessoa(parmCandidato.pessoa().tipo());
		linha.setIdPessoa(parmCandidato.pessoa().id());
		linha.setTipoEntrada(parmCandidato.tipoEntrada());
		linha.setNumeroMascarado(parmNumero == null ? null : WhatsappFormato.mascara(parmNumero));
		linha.setEstado(parmResultado.estado());
		linha.setErro(parmResultado.erro());
		linha.setContacto(parmContacto);
		regista(parmTenant, linha, parmCandidato.idEntrada(), parmResultado.wamid(), parmIdUtilizador,
				LocalDateTime.now());
	}

	// ==================== utilitarios ====================

	private static String formata(Timestamp parmData) {
		return parmData == null ? null : parmData.toLocalDateTime().format(DATA_HORA);
	}

	private static Integer inteiro(ResultSet rs, String parmColuna) throws SQLException {
		int valor = rs.getInt(parmColuna);
		return rs.wasNull() ? null : valor;
	}

	private static IllegalStateException erroBD(String parmMetodo, SQLException e) {
		log.error("WhatsappHelper | " + parmMetodo + " | Erro: " + e.getMessage(), e);
		return new IllegalStateException("Erro de base de dados.", e);
	}

	private static void rollback(Connection conn) {
		if (conn != null) {
			try {
				conn.rollback();
			} catch (SQLException e) {
				// ignore
			}
		}
	}

	private void fecha(Connection conn) {
		if (conn != null) {
			try {
				conn.setAutoCommit(true);
			} catch (SQLException e) {
				// ignore
			}
			dbUtils.closeConnection(conn);
		}
	}
}
