package sm.core.helper;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import sm.core.config.Auth;
import sm.core.config.SecurityProperties;
import sm.core.data.PermissaoData;
import sm.core.data.PermissaoPerfilData;
import sm.core.security.ConflitoException;
import sm.core.security.Identidade;
import sm.core.security.PedidoInvalidoException;

/**
 * Permissoes por perfil e por tenant (tabelas da V20). Sem linha em permissao_tenant vale
 * permissao_omissao; sem linha de omissao vale '0' (recusa). O ADMIN tem sempre tudo e nao
 * le a BD; o ATLETA tem valores fixos (Q1). Erro de leitura = tudo recusado (R16). Sem cache:
 * o efeito no backend e imediato (R13).
 */
@Component
public class PermissaoHelper {

	private static final Logger log = LoggerFactory.getLogger(PermissaoHelper.class);

	public static final String VER_FICHAS = "VER_FICHAS";
	public static final String EDITAR_FICHAS = "EDITAR_FICHAS";
	public static final String VER_PERFORMANCE = "VER_PERFORMANCE";
	public static final String GERIR_PRESENCAS = "GERIR_PRESENCAS";
	public static final String VER_JOGOS = "VER_JOGOS";
	public static final String EDITAR_JOGOS = "EDITAR_JOGOS";

	/** Pela ordem do catalogo. */
	public static final List<String> CODIGOS = List.of(VER_FICHAS, EDITAR_FICHAS, VER_PERFORMANCE, GERIR_PRESENCAS,
			VER_JOGOS, EDITAR_JOGOS);

	public static final List<String> PERFIS_CONFIGURAVEIS = List.of(Identidade.PERFIL_TREINADOR,
			Identidade.PERFIL_UTILIZADOR, Identidade.PERFIL_STAFF);

	/** R6: a permissao so vale com a de que depende. */
	public static final Map<String, String> REQUER = Map.of(EDITAR_FICHAS, VER_FICHAS, EDITAR_JOGOS, VER_JOGOS);

	/** Q1: so para o ecra; o backend nao aplica permissoes ao ATLETA. */
	public static final Map<String, Boolean> ATLETA_FIXO = Map.of(VER_FICHAS, true, EDITAR_FICHAS, true,
			VER_PERFORMANCE, false, GERIR_PRESENCAS, false, VER_JOGOS, true, EDITAR_JOGOS, false);

	private static final String SQL_EFETIVAS = "select p.id, p.codigo, p.nome, p.descricao, "
			+ "coalesce(pt.estado, po.estado, '0') as estado, coalesce(po.estado, '0') as omissao from permissao p "
			+ "left join permissao_omissao po on po.id_permissao = p.id and po.perfil = ? "
			+ "left join permissao_tenant pt on pt.id_permissao = p.id and pt.tenant_id = ? and pt.perfil = ? "
			+ "order by p.ordem, p.id";

	private final DBUtils dbUtils;
	private final Auth auth;

	public PermissaoHelper(DBUtils dbUtils, SecurityProperties properties) {
		this.dbUtils = dbUtils;
		this.auth = properties.getAuth();
	}

	/** Q13: STAFF, TREINADOR ou, para tudo o resto que nao seja ADMIN nem ATLETA, UTILIZADOR. */
	public static String perfilConfiguravel(Identidade parmIdentidade) {
		if (parmIdentidade.isStaff()) {
			return Identidade.PERFIL_STAFF;
		}
		if (parmIdentidade.isTreinador()) {
			return Identidade.PERFIL_TREINADOR;
		}
		return Identidade.PERFIL_UTILIZADOR;
	}

	private static PreparedStatement efetivasStatement(Connection conn, int parmTenantId, String parmPerfil)
			throws SQLException {
		PreparedStatement preparedStatement = conn.prepareStatement(SQL_EFETIVAS);
		preparedStatement.setString(1, parmPerfil);
		preparedStatement.setInt(2, parmTenantId);
		preparedStatement.setString(3, parmPerfil);
		return preparedStatement;
	}

	/** Valor efetivo de cada codigo no tenant e perfil (sem o R6). Erro de SQL = mapa vazio (R16). */
	public Map<String, Boolean> efetivas(int parmTenantId, String parmPerfil) {
		Map<String, Boolean> mapa = new HashMap<>();
		try (Connection conn = dbUtils.getConnection()) {
			ResultSet rs = efetivasStatement(conn, parmTenantId, parmPerfil).executeQuery();
			while (rs.next()) {
				mapa.put(rs.getString("codigo"), "1".equals(rs.getString("estado")));
			}
		} catch (SQLException e) {
			log.error("PermissaoHelper | efetivas | Erro: " + e.getMessage(), e);
			mapa.clear();
		}
		return mapa;
	}

	/** D-F: o codigo vale, e o de que depende tambem. Codigo em falta = false. */
	private static boolean comDependencia(Map<String, Boolean> parmValores, String parmCodigo) {
		String requer = REQUER.get(parmCodigo);
		return Boolean.TRUE.equals(parmValores.get(parmCodigo))
				&& (requer == null || Boolean.TRUE.equals(parmValores.get(requer)));
	}

	/**
	 * @throws IllegalArgumentException sem identidade (o chamador trata o pedido sem token, D-J)
	 */
	public boolean tem(Identidade parmIdentidade, String parmCodigo) {
		if (parmIdentidade == null) {
			throw new IllegalArgumentException("Identidade em falta.");
		}
		if (parmIdentidade.isAdmin()) {
			return true;
		}
		if (parmIdentidade.isAtleta()) {
			return Boolean.TRUE.equals(ATLETA_FIXO.get(parmCodigo));
		}
		return comDependencia(efetivas(parmIdentidade.getTenantId(), perfilConfiguravel(parmIdentidade)), parmCodigo);
	}

	/** As 6 permissoes {codigo, ativo} do perfil do token, pela ordem do catalogo. */
	public List<Map<String, Object>> getPermissoes(Identidade parmIdentidade) {
		Map<String, Boolean> valores = null;
		if (!parmIdentidade.isAdmin() && !parmIdentidade.isAtleta()) {
			valores = efetivas(parmIdentidade.getTenantId(), perfilConfiguravel(parmIdentidade));
		}
		List<Map<String, Object>> lista = new ArrayList<>();
		for (String codigo : CODIGOS) {
			Map<String, Object> item = new LinkedHashMap<>();
			item.put("codigo", codigo);
			if (parmIdentidade.isAdmin()) {
				item.put("ativo", true);
			} else if (parmIdentidade.isAtleta()) {
				item.put("ativo", ATLETA_FIXO.get(codigo));
			} else {
				item.put("ativo", comDependencia(valores, codigo));
			}
			lista.add(item);
		}
		return lista;
	}

	/** Q12: retirar permissoes so com token obrigatorio (o mesmo criterio do LoginHelper.aceitaStaff). */
	public boolean aceitaRestricoes() {
		return auth.isEnabled() && auth.isEnforce();
	}

	/**
	 * Gestao (ADMIN): os 3 perfis configuraveis com as permissoes e a ultima alteracao.
	 *
	 * @throws IllegalStateException erro de BD (500)
	 */
	public Map<String, Object> getPermissoesAdmin(int parmTenantId) {
		Map<String, Object> resultado = new LinkedHashMap<>();
		resultado.put("restricoesAceites", aceitaRestricoes());
		List<PermissaoPerfilData> perfis = new ArrayList<>();
		try (Connection conn = dbUtils.getConnection()) {
			for (String perfil : PERFIS_CONFIGURAVEIS) {
				perfis.add(carregaPerfil(conn, parmTenantId, perfil));
			}
		} catch (SQLException e) {
			log.error("PermissaoHelper | getPermissoesAdmin | Erro: " + e.getMessage(), e);
			throw new IllegalStateException("Erro ao ler as permissões.", e);
		}
		resultado.put("perfis", perfis);
		return resultado;
	}

	/** Permissoes do perfil (valor efetivo, sem o R6), com a omissao, e o registo mais recente do historico. */
	public PermissaoPerfilData carregaPerfil(Connection conn, int parmTenantId, String parmPerfil) throws SQLException {
		PermissaoPerfilData perfil = new PermissaoPerfilData();
		perfil.setPerfil(parmPerfil);
		List<PermissaoData> permissoes = new ArrayList<>();
		ResultSet rs = efetivasStatement(conn, parmTenantId, parmPerfil).executeQuery();
		while (rs.next()) {
			PermissaoData item = new PermissaoData();
			item.setCodigo(rs.getString("codigo"));
			item.setNome(rs.getString("nome"));
			item.setDescricao(rs.getString("descricao"));
			item.setAtivo("1".equals(rs.getString("estado")));
			item.setOmissao("1".equals(rs.getString("omissao")));
			item.setRequer(REQUER.get(item.getCodigo()));
			permissoes.add(item);
		}
		perfil.setPermissoes(permissoes);

		PreparedStatement psUltima = conn.prepareStatement("select h.`data`, u.nome from permissao_tenant_historico h "
				+ "left join utilizadores u on u.id = h.id_utilizador where h.tenant_id = ? and h.perfil = ? "
				+ "order by h.`data` desc, h.id desc LIMIT 1");
		psUltima.setInt(1, parmTenantId);
		psUltima.setString(2, parmPerfil);
		ResultSet rsUltima = psUltima.executeQuery();
		if (rsUltima.next()) {
			perfil.setDataAlteracao(rsUltima.getTimestamp(1));
			perfil.setAlteradoPor(rsUltima.getString(2));
		}
		return perfil;
	}

	/** @return o perfil em maiusculas, se for configuravel */
	private static String validaPerfil(String parmPerfil) {
		String perfil = parmPerfil == null ? "" : parmPerfil.trim().toUpperCase();
		if (!PERFIS_CONFIGURAVEIS.contains(perfil)) {
			throw new PedidoInvalidoException("Perfil não configurável.");
		}
		return perfil;
	}

	/** Linhas do catalogo (id, efetivo, omissao) por codigo. */
	private static final class Linha {
		int id;
		boolean efetivo;
		boolean omissao;
	}

	private static Map<String, Linha> linhas(Connection conn, int parmTenantId, String parmPerfil) throws SQLException {
		Map<String, Linha> mapa = new HashMap<>();
		ResultSet rs = efetivasStatement(conn, parmTenantId, parmPerfil).executeQuery();
		while (rs.next()) {
			Linha linha = new Linha();
			linha.id = rs.getInt("id");
			linha.efetivo = "1".equals(rs.getString("estado"));
			linha.omissao = "1".equals(rs.getString("omissao"));
			mapa.put(rs.getString("codigo"), linha);
		}
		for (String codigo : CODIGOS) {
			if (!mapa.containsKey(codigo)) {
				throw new SQLException("Permissão em falta no catálogo: " + codigo);
			}
		}
		return mapa;
	}

	private static void insereHistorico(Connection conn, int parmIdPermissao, int parmTenantId, String parmPerfil,
			boolean parmAnterior, boolean parmNovo, String parmMotivo, int parmIdUtilizador) throws SQLException {
		PreparedStatement psHistorico = conn.prepareStatement("insert into permissao_tenant_historico(id_permissao, "
				+ "tenant_id, perfil, estado_anterior, estado, motivo, `data`, id_utilizador) "
				+ "values (?, ?, ?, ?, ?, ?, now(), ?)");
		psHistorico.setInt(1, parmIdPermissao);
		psHistorico.setInt(2, parmTenantId);
		psHistorico.setString(3, parmPerfil);
		psHistorico.setString(4, parmAnterior ? "1" : "0");
		psHistorico.setString(5, parmNovo ? "1" : "0");
		psHistorico.setString(6, parmMotivo);
		psHistorico.setInt(7, parmIdUtilizador);
		psHistorico.executeUpdate();
	}

	/**
	 * Grava as 6 permissoes de um perfil numa transacao (D-G), com uma linha de historico por cada
	 * uma que muda. Sem diferencas nao grava nada.
	 *
	 * @throws PedidoInvalidoException  perfil, lista ou dependencias invalidas (400)
	 * @throws ConflitoException        retirar permissoes sem token obrigatorio (Q12, 409)
	 * @throws IllegalStateException    erro de BD, com rollback (500)
	 */
	public PermissaoPerfilData setPermissoesPerfil(int parmTenantId, String parmPerfil, List<PermissaoData> parmPermissoes,
			int parmIdUtilizador) {
		String perfil = validaPerfil(parmPerfil);
		String seis = "Têm de vir as 6 permissões, sem repetições.";
		if (parmPermissoes == null) {
			throw new PedidoInvalidoException(seis);
		}
		Map<String, Boolean> novos = new HashMap<>();
		for (PermissaoData item : parmPermissoes) {
			String codigo = item == null || item.getCodigo() == null ? null : item.getCodigo().trim();
			if (codigo == null || !CODIGOS.contains(codigo)) {
				throw new PedidoInvalidoException("Permissão desconhecida: " + (item == null ? null : item.getCodigo()));
			}
			if (novos.put(codigo, item.isAtivo()) != null) {
				throw new PedidoInvalidoException(seis);
			}
		}
		if (novos.size() != CODIGOS.size()) {
			throw new PedidoInvalidoException(seis);
		}
		if (novos.get(EDITAR_FICHAS) && !novos.get(VER_FICHAS)) {
			throw new PedidoInvalidoException("Editar fichas exige Ver fichas.");
		}
		if (novos.get(EDITAR_JOGOS) && !novos.get(VER_JOGOS)) {
			throw new PedidoInvalidoException("Editar jogos exige Ver jogos.");
		}

		Connection conn = null;
		try {
			conn = dbUtils.getConnection();
			Map<String, Linha> atuais = linhas(conn, parmTenantId, perfil);
			if (!aceitaRestricoes()) {
				for (String codigo : CODIGOS) {
					if (!novos.get(codigo) && atuais.get(codigo).omissao) {
						throw new ConflitoException(
								"Só é possível retirar permissões com a autenticação obrigatória ativa.");
					}
				}
			}

			conn.setAutoCommit(false);
			int alteradas = 0;
			for (String codigo : CODIGOS) {
				Linha atual = atuais.get(codigo);
				boolean novo = novos.get(codigo);
				if (novo == atual.efetivo) {
					continue;
				}
				PreparedStatement psEstado = conn.prepareStatement("insert into permissao_tenant(id_permissao, "
						+ "tenant_id, perfil, estado, data_alteracao, id_utilizador_alteracao) values (?, ?, ?, ?, now(), ?) "
						+ "on duplicate key update estado = values(estado), data_alteracao = now(), "
						+ "id_utilizador_alteracao = values(id_utilizador_alteracao)");
				psEstado.setInt(1, atual.id);
				psEstado.setInt(2, parmTenantId);
				psEstado.setString(3, perfil);
				psEstado.setString(4, novo ? "1" : "0");
				psEstado.setInt(5, parmIdUtilizador);
				psEstado.executeUpdate();
				insereHistorico(conn, atual.id, parmTenantId, perfil, atual.efetivo, novo, "ALTERACAO",
						parmIdUtilizador);
				alteradas++;
			}
			conn.commit();
			conn.setAutoCommit(true);
			log.info("PermissaoHelper | setPermissoesPerfil | tenant:{} perfil:{} alteradas:{} utilizador:{}",
					parmTenantId, perfil, alteradas, parmIdUtilizador);
			return carregaPerfil(conn, parmTenantId, perfil);
		} catch (SQLException e) {
			log.error("PermissaoHelper | setPermissoesPerfil | Erro: " + e.getMessage(), e);
			rollback(conn);
			throw new IllegalStateException("Erro ao gravar as permissões.", e);
		} finally {
			dbUtils.closeConnection(conn);
		}
	}

	/**
	 * Q16: volta o perfil aos valores por omissao (apaga as linhas do clube e do perfil) e regista no
	 * historico, com motivo REPOR, cada permissao que muda.
	 *
	 * @throws PedidoInvalidoException perfil invalido (400)
	 * @throws IllegalStateException   erro de BD, com rollback (500)
	 */
	public PermissaoPerfilData reporPerfil(int parmTenantId, String parmPerfil, int parmIdUtilizador) {
		String perfil = validaPerfil(parmPerfil);
		Connection conn = null;
		try {
			conn = dbUtils.getConnection();
			Map<String, Linha> atuais = linhas(conn, parmTenantId, perfil);
			conn.setAutoCommit(false);
			for (String codigo : CODIGOS) {
				Linha atual = atuais.get(codigo);
				if (atual.efetivo != atual.omissao) {
					insereHistorico(conn, atual.id, parmTenantId, perfil, atual.efetivo, atual.omissao, "REPOR",
							parmIdUtilizador);
				}
			}
			PreparedStatement psApaga = conn
					.prepareStatement("delete from permissao_tenant where tenant_id = ? and perfil = ?");
			psApaga.setInt(1, parmTenantId);
			psApaga.setString(2, perfil);
			psApaga.executeUpdate();
			conn.commit();
			conn.setAutoCommit(true);
			log.info("PermissaoHelper | reporPerfil | tenant:{} perfil:{} utilizador:{}", parmTenantId, perfil,
					parmIdUtilizador);
			return carregaPerfil(conn, parmTenantId, perfil);
		} catch (SQLException e) {
			log.error("PermissaoHelper | reporPerfil | Erro: " + e.getMessage(), e);
			rollback(conn);
			throw new IllegalStateException("Erro ao repor as permissões.", e);
		} finally {
			dbUtils.closeConnection(conn);
		}
	}

	private static void rollback(Connection conn) {
		if (conn != null) {
			try {
				conn.rollback();
			} catch (Exception ex) {
				// ignore
			}
		}
	}
}
