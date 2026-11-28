package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import sm.core.config.Auth;
import sm.core.config.SecurityProperties;
import sm.core.data.JogadorJogo;
import sm.core.data.JogoData;
import sm.core.security.AcessoNegadoException;
import sm.core.security.Identidade;
import sm.core.security.TipoRecurso;

/**
 * Verificacoes de pertenca dos recursos (D4) usadas pela matriz de acesso
 * ({@code AutorizacaoInterceptor}) e pelos controllers para os ids que vem no corpo.
 */
@Component
public class AutorizacaoHelper {

	private static final Logger log = LoggerFactory.getLogger(AutorizacaoHelper.class);

	private final DBUtils dbUtils;
	private final Auth auth;
	private final AtomicLong negadosDesdeUltimoLog = new AtomicLong();
	private final AtomicLong ultimoLogMillis = new AtomicLong();

	@Autowired
	private FuncionalidadeHelper funcionalidadeHelper;

	@Autowired
	private PermissaoHelper permissaoHelper;

	public AutorizacaoHelper(DBUtils dbUtils, SecurityProperties properties) {
		this.dbUtils = dbUtils;
		this.auth = properties.getAuth();
	}

	private static String sqlPertenca(TipoRecurso parmTipo) {
		switch (parmTipo) {
		case JOGADOR:
			return "select 1 from jogador where id=? and tenant_id=? LIMIT 1";
		case STAFF:
			return "select 1 from staff where id=? and tenant_id=? LIMIT 1";
		case UTILIZADOR:
			return "select 1 from utilizadores where id=? and tenant_id=? LIMIT 1";
		case EPOCA:
			return "select 1 from epoca where id=? and tenant_id=? LIMIT 1";
		case EQUIPA:
			return "select 1 from escalao_epoca ee inner join epoca e on e.id=ee.id_epoca where ee.id=? and e.tenant_id=? LIMIT 1";
		case JOGO:
			return "select 1 from jogo j inner join epoca e on e.id=j.epoca_id where j.id=? and e.tenant_id=? LIMIT 1";
		case PRESENCA:
			return "select 1 from presencas p inner join escalao_epoca ee on ee.id=p.id_equipa "
					+ "inner join epoca e on e.id=ee.id_epoca where p.id=? and e.tenant_id=? LIMIT 1";
		case EVENTO:
			return "select 1 from jogo_evento ev inner join jogo j on j.id=ev.id_jogo "
					+ "inner join epoca e on e.id=j.epoca_id where ev.id=? and e.tenant_id=? LIMIT 1";
		case MICRO_CICLO:
			return "select 1 from micro_ciclo where id=? and tenant_id=? LIMIT 1";
		case TREINO:
			return "select 1 from treino t inner join micro_ciclo m on m.id=t.id_micro_ciclo "
					+ "where t.id=? and m.tenant_id=? LIMIT 1";
		default:
			throw new IllegalArgumentException("Tipo de recurso sem regra: " + parmTipo);
		}
	}

	/** O recurso pertence ao tenant. Em erro de BD devolve {@code false} (recusa). */
	public boolean pertenceAoTenant(TipoRecurso parmTipo, int parmId, int parmTenantId) {
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(sqlPertenca(parmTipo));
			preparedStatement.setInt(1, parmId);
			preparedStatement.setInt(2, parmTenantId);
			return preparedStatement.executeQuery().next();
		} catch (SQLException e) {
			log.error("Erro em pertenceAoTenant: " + e.getMessage(), e);
			return false;
		}
	}

	/** O jogador consta no jogo (os mesmos jogos de getJogosByJogadorId). */
	public boolean jogoDoAtleta(int parmIdJogo, int parmIdJogador) {
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement(
					"select 1 from jogo_jogador where id_jogo=? and id_jogador=? and estado<>'INDISPONÍVEL' LIMIT 1");
			preparedStatement.setInt(1, parmIdJogo);
			preparedStatement.setInt(2, parmIdJogador);
			return preparedStatement.executeQuery().next();
		} catch (SQLException e) {
			log.error("Erro em jogoDoAtleta: " + e.getMessage(), e);
			return false;
		}
	}

	/**
	 * D24: treino aprovado alguma vez, em APROVADO ou CANCELADO, do tenant, em que o
	 * jogador (ativo) e convocado efetivo (ACRESCENTADO ou ainda na equipa).
	 */
	public boolean treinoDoAtleta(int parmIdTreino, int parmIdJogador, int parmTenantId) {
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement("select 1 from treino t "
					+ "inner join micro_ciclo m on m.id=t.id_micro_ciclo "
					+ "inner join treino_convocado tc on tc.id_treino=t.id and tc.id_jogador=? and tc.estado='1' "
					+ "inner join jogador j on j.id=tc.id_jogador and j.estado='1' "
					+ "where t.id=? and m.tenant_id=? and t.estado in ('APROVADO','CANCELADO') "
					// v9 (Z3): o mesmo filtro de treinosAtleta (publicado, ou cancelado depois de publicado)
					+ "and " + MicroCicloHelper.MC_VISIVEL_ATLETA + " "
					+ "and t.data_aprovacao is not null and (tc.origem='ACRESCENTADO' or exists (select 1 "
					+ "from escalao_epoca_jogador eej where eej.id_escalao_epoca=t.id_equipa and eej.id_jogador=tc.id_jogador)) "
					+ "LIMIT 1");
			preparedStatement.setInt(1, parmIdJogador);
			preparedStatement.setInt(2, parmIdTreino);
			preparedStatement.setInt(3, parmTenantId);
			return preparedStatement.executeQuery().next();
		} catch (SQLException e) {
			log.error("Erro em treinoDoAtleta: " + e.getMessage(), e);
			return false;
		}
	}

	/**
	 * Equipa(s) do recurso, para a pertenca do STAFF ({@code null}: tipo nao permitido ao STAFF).
	 * JOGADOR e STAFF: as equipas em que estao no plantel (R11).
	 */
	private static String sqlEquipaDoRecurso(TipoRecurso parmTipo) {
		switch (parmTipo) {
		case EQUIPA:
			return "?";
		case JOGO:
			return "select j.equipa_id from jogo j where j.id = ?";
		case PRESENCA:
			return "select p.id_equipa from presencas p where p.id = ?";
		case EVENTO:
			return "select j.equipa_id from jogo_evento ev inner join jogo j on j.id = ev.id_jogo where ev.id = ?";
		case TREINO:
			// evento de grupo (id_equipa NULL): recusa
			return "select t.id_equipa from treino t where t.id = ?";
		case JOGADOR:
			return "select eej.id_escalao_epoca from escalao_epoca_jogador eej where eej.id_jogador = ?";
		case STAFF:
			return "select ees.id_escalao_epoca from escalao_epoca_staff ees where ees.id_staff = ?";
		default:
			return null;
		}
	}

	/**
	 * STAFF: a equipa do recurso (ou, para JOGADOR e STAFF, uma das equipas do plantel) e uma
	 * equipa da conta ({@code utilizadores_escalao}) na epoca ativa do tenant. Em erro de BD
	 * devolve {@code false} (recusa).
	 */
	public boolean equipaDaConta(TipoRecurso parmTipo, int parmId, Identidade parmIdentidade) {
		String equipa = sqlEquipaDoRecurso(parmTipo);
		if (equipa == null) {
			return false;
		}
		try (Connection conn = dbUtils.getConnection()) {
			PreparedStatement preparedStatement = conn.prepareStatement("select 1 from utilizadores_escalao ue "
					+ "inner join escalao_epoca ee on ee.id = ue.id_escalao_epoca "
					+ "inner join epoca e on e.id = ee.id_epoca "
					+ "where ue.id_utilizador = ? and e.tenant_id = ? and e.estado = '1' "
					+ "and ue.id_escalao_epoca in (" + equipa + ") LIMIT 1");
			preparedStatement.setInt(1, parmIdentidade.getIdUtilizador());
			preparedStatement.setInt(2, parmIdentidade.getTenantId());
			preparedStatement.setInt(3, parmId);
			return preparedStatement.executeQuery().next();
		} catch (SQLException e) {
			log.error("Erro em equipaDaConta: " + e.getMessage(), e);
			return false;
		}
	}

	/**
	 * Staff: o recurso e do tenant do token. STAFF: so recursos das equipas da conta na
	 * epoca ativa. ATLETA: so o proprio jogador e os seus jogos.
	 */
	public boolean temAcessoAoRecurso(Identidade parmIdentidade, TipoRecurso parmTipo, int parmId) {
		if (parmIdentidade.isStaff()) {
			return equipaDaConta(parmTipo, parmId, parmIdentidade);
		}
		if (parmIdentidade.isAtleta()) {
			Integer jid = parmIdentidade.getIdJogador();
			if (jid == null) {
				return false;
			}
			if (parmTipo == TipoRecurso.JOGADOR) {
				return parmId == jid;
			}
			if (parmTipo == TipoRecurso.JOGO) {
				return jogoDoAtleta(parmId, jid);
			}
			if (parmTipo == TipoRecurso.TREINO) {
				return treinoDoAtleta(parmId, jid, parmIdentidade.getTenantId());
			}
			return false;
		}
		return pertenceAoTenant(parmTipo, parmId, parmIdentidade.getTenantId());
	}

	/**
	 * Verifica um id que vem no corpo do pedido. Sem identidade (token antigo ou
	 * ausente) nao faz nada: o filtro de token ja tratou do pedido.
	 */
	public void verificaCorpo(HttpServletRequest parmRequest, TipoRecurso parmTipo, int parmId) {
		Identidade identidade = Identidade.de(parmRequest);
		if (identidade != null && !temAcessoAoRecurso(identidade, parmTipo, parmId)) {
			nega(identidade, parmRequest, "corpo " + parmTipo + "=" + parmId);
		}
	}

	/**
	 * Recusa: ATLETA e STAFF sempre; os outros perfis so com {@code authorization-mode=ENFORCE}, senao
	 * fica so o registo "REPORT: seria negado".
	 *
	 * @throws AcessoNegadoException quando a recusa e aplicada
	 */
	public void nega(Identidade parmIdentidade, HttpServletRequest parmRequest, String parmMotivo) {
		boolean aplica = parmIdentidade.isAtleta() || parmIdentidade.isStaff() || auth.isAuthorizationEnforce();
		logNegado(aplica ? "negado" : "REPORT: seria negado", parmIdentidade, parmRequest, parmMotivo);
		if (aplica) {
			throw new AcessoNegadoException();
		}
	}

	/**
	 * Permissao configuravel do perfil (gestao-perfis, D-E). Nao faz nada sem codigo, sem
	 * identidade (D-J), ao ADMIN nem ao ATLETA (Q1). Para os outros, a recusa aplica-se sempre,
	 * em qualquer {@code authorization-mode} (R15).
	 *
	 * @throws AcessoNegadoException sem a permissao
	 */
	public void exigePermissao(Identidade parmIdentidade, String parmCodigo, HttpServletRequest parmRequest) {
		if (parmCodigo == null || parmIdentidade == null || parmIdentidade.isAdmin() || parmIdentidade.isAtleta()) {
			return;
		}
		if (!permissaoHelper.tem(parmIdentidade, parmCodigo)) {
			logNegado("negado", parmIdentidade, parmRequest, "permissao " + parmCodigo);
			throw new AcessoNegadoException();
		}
	}

	/**
	 * Recusa sem depender do {@code authorization-mode} (super-utilizadores, D7): usada nas rotas
	 * {@code superUtilizador()} quando falha o tenant ou o recurso.
	 *
	 * @throws AcessoNegadoException sempre
	 */
	public void negaSempre(Identidade parmIdentidade, HttpServletRequest parmRequest, String parmMotivo) {
		logNegado("negado", parmIdentidade, parmRequest, parmMotivo);
		throw new AcessoNegadoException();
	}

	/**
	 * Conta super-utilizador: perfil ADMIN e {@code tenant:user} na lista
	 * {@code sm.core.security.auth.super-utilizadores}. Lista vazia: ninguem (falha fechada).
	 */
	public boolean isSuperUtilizador(int parmTenantId, String parmUser, String parmPerfil) {
		if (parmUser == null || parmPerfil == null || !"ADMIN".equalsIgnoreCase(parmPerfil.trim())) {
			return false;
		}
		List<String> lista = auth.getSuperUtilizadores();
		if (lista == null) {
			return false;
		}
		for (String entrada : lista) {
			if (entradaCorresponde(entrada, parmTenantId, parmUser)) {
				return true;
			}
		}
		return false;
	}

	/** Entrada {@code tenant_id:user}: separador so na primeira ocorrencia de {@code :}, user sem maiusculas. */
	static boolean entradaCorresponde(String parmEntrada, int parmTenantId, String parmUser) {
		if (parmEntrada == null || parmUser == null) {
			return false;
		}
		String[] partes = parmEntrada.split(":", 2);
		return partes.length == 2 && partes[0].trim().equals(String.valueOf(parmTenantId))
				&& partes[1].trim().equalsIgnoreCase(parmUser.trim());
	}

	/** Formato {@code <inteiro>:<texto>} (texto nao vazio). */
	static boolean entradaValida(String parmEntrada) {
		if (parmEntrada == null) {
			return false;
		}
		String[] partes = parmEntrada.split(":", 2);
		return partes.length == 2 && partes[0].trim().matches("\\d+") && !partes[1].trim().isEmpty();
	}

	/**
	 * Rota reservada a super-utilizadores. Aplicado sempre, em qualquer modo e tambem sem
	 * identidade, como {@code exigePermissao}.
	 *
	 * @throws AcessoNegadoException sem identidade ou se a conta nao for super-utilizador
	 */
	public void exigeSuperUtilizador(Identidade parmIdentidade, HttpServletRequest parmRequest) {
		if (parmIdentidade == null) {
			// sem log por utilizador: o filtro de token ja regista o pedido sem token
			throw new AcessoNegadoException();
		}
		if (!isSuperUtilizador(parmIdentidade.getTenantId(), parmIdentidade.getUser(), parmIdentidade.getPerfil())) {
			logNegado("negado", parmIdentidade, parmRequest, "super-utilizador");
			throw new AcessoNegadoException();
		}
	}

	/** Aviso no arranque sobre a lista de super-utilizadores (sem registar nomes de utilizador). */
	@PostConstruct
	void avisaSuperUtilizadores() {
		List<String> lista = auth.getSuperUtilizadores();
		int validas = 0;
		if (lista != null) {
			for (int i = 0; i < lista.size(); i++) {
				if (entradaValida(lista.get(i))) {
					validas++;
				} else {
					log.warn("Entrada {} de sm.core.security.auth.super-utilizadores mal formada (esperado tenant_id:user).",
							i + 1);
				}
			}
		}
		if (validas == 0) {
			log.warn("Nenhum super-utilizador configurado (sm.core.security.auth.super-utilizadores): ninguem pode mudar "
					+ "a epoca, criar/apagar equipas nem ver o historico de logins.");
		} else {
			log.info("Super-utilizadores configurados: {}", validas);
		}
	}

	/**
	 * Self-check do parser da lista, fora do runtime e sem testes Maven. Correr com
	 * {@code java -cp target/classes;<slf4j-api.jar>;<tomcat-embed-core.jar> sm.core.helper.AutorizacaoHelper}.
	 */
	public static void main(String[] args) {
		confirma(entradaCorresponde("1:Nuno", 1, "Nuno"), "igual");
		confirma(entradaCorresponde(" 1 : nuno ", 1, "NUNO "), "trim e maiusculas");
		confirma(!entradaCorresponde("1:Nuno", 2, "Nuno"), "outro tenant");
		confirma(!entradaCorresponde("1:Nuno", 1, "Nunos"), "outro user");
		confirma(!entradaCorresponde("Nuno", 1, "Nuno"), "sem separador");
		confirma(!entradaCorresponde("", 1, ""), "vazia");
		confirma(!entradaCorresponde(null, 1, "Nuno"), "nula");
		confirma(!entradaCorresponde("1:Nuno", 1, null), "user nulo");
		confirma(entradaCorresponde("1:a:b", 1, "a:b"), "so a primeira ocorrencia de :");
		confirma(!entradaCorresponde("01:Nuno", 1, "Nuno"), "tenant comparado como texto");
		confirma(entradaValida("3:Nuno"), "valida");
		confirma(!entradaValida("x:Nuno"), "tenant nao numerico");
		confirma(!entradaValida("3:"), "user vazio");
		confirma(!entradaValida("3"), "sem separador");
		confirma(!entradaValida(null), "nula");
		System.out.println("AutorizacaoHelper self-check OK");
	}

	private static void confirma(boolean parmCondicao, String parmCaso) {
		if (!parmCondicao) {
			throw new IllegalStateException("self-check falhou: " + parmCaso);
		}
	}

	/**
	 * Identidade obrigatoria (token v2) e tenant da rota igual ao do token. Aplicado
	 * sempre, em REPORT e em ENFORCE (D9).
	 *
	 * @throws AcessoNegadoException sem identidade ou com outro tenant
	 */
	public Identidade exigeIdentidade(HttpServletRequest parmRequest, int parmTenantRota) {
		Identidade identidade = Identidade.de(parmRequest);
		if (identidade == null || identidade.getTenantId() != parmTenantRota) {
			throw new AcessoNegadoException();
		}
		return identidade;
	}

	/**
	 * {@link #exigeIdentidade} e a funcionalidade ligada no tenant. Aplicado sempre (D9, R59).
	 *
	 * @throws AcessoNegadoException sem identidade, com outro tenant ou funcionalidade desligada
	 */
	public Identidade exigeFuncionalidade(HttpServletRequest parmRequest, int parmTenantRota, String parmCodigo) {
		Identidade identidade = exigeIdentidade(parmRequest, parmTenantRota);
		if (!funcionalidadeHelper.isAtiva(identidade.getTenantId(), parmCodigo)) {
			throw new AcessoNegadoException();
		}
		return identidade;
	}

	/** Q7: para o ATLETA, o obs de cada jogador do jogo (motivo de indisponibilidade) vem a null. */
	public static void limpaObsJogadores(JogoData parmJogo) {
		if (parmJogo == null) {
			return;
		}
		limpaObsJogadores(parmJogo.getJogadores());
		if (parmJogo.getConfig() != null) {
			limpaObsJogadores(parmJogo.getConfig().getJogadores());
		}
	}

	public static void limpaObsJogadores(List<JogadorJogo> parmJogadores) {
		if (parmJogadores != null) {
			for (JogadorJogo jogador : parmJogadores) {
				jogador.setObs(null);
			}
		}
	}

	/** Log com throttling (R22), como no TokenAuthenticationFilter. */
	private void logNegado(String parmTipo, Identidade parmIdentidade, HttpServletRequest parmRequest,
			String parmMotivo) {
		long count = negadosDesdeUltimoLog.incrementAndGet();
		long now = System.currentTimeMillis();
		long interval = Math.max(1000L, auth.getReportLogIntervalMillis());
		long last = ultimoLogMillis.get();
		if (now - last >= interval && ultimoLogMillis.compareAndSet(last, now)) {
			log.warn("AutorizacaoInterceptor | {} pedidos recusados desde o ultimo aviso | {} | user={} tid={} perfil={} "
					+ "uri={} motivo={}", count, parmTipo, parmIdentidade.getUser(), parmIdentidade.getTenantId(),
					parmIdentidade.getPerfil(), parmRequest.getRequestURI(), parmMotivo);
			negadosDesdeUltimoLog.set(0L);
		} else {
			log.debug("AutorizacaoInterceptor | {} | user={} tid={} perfil={} uri={} motivo={}", parmTipo,
					parmIdentidade.getUser(), parmIdentidade.getTenantId(), parmIdentidade.getPerfil(),
					parmRequest.getRequestURI(), parmMotivo);
		}
	}
}
