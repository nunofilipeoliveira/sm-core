package sm.core.data;

import java.sql.Timestamp;
import java.util.List;

/**
 * Permissoes de um perfil no tenant (PermissaoWS). No pedido de setPermissoesPerfil vem
 * perfil e permissoes[codigo, ativo]; em reporPermissoesPerfil so o perfil.
 * alteradoPor e dataAlteracao sao do registo mais recente do historico do perfil.
 */
public class PermissaoPerfilData {

	private String perfil;
	private List<PermissaoData> permissoes;
	private String alteradoPor;
	private Timestamp dataAlteracao;

	public PermissaoPerfilData() {
	}

	public String getPerfil() {
		return perfil;
	}

	public void setPerfil(String perfil) {
		this.perfil = perfil;
	}

	public List<PermissaoData> getPermissoes() {
		return permissoes;
	}

	public void setPermissoes(List<PermissaoData> permissoes) {
		this.permissoes = permissoes;
	}

	public String getAlteradoPor() {
		return alteradoPor;
	}

	public void setAlteradoPor(String alteradoPor) {
		this.alteradoPor = alteradoPor;
	}

	public Timestamp getDataAlteracao() {
		return dataAlteracao;
	}

	public void setDataAlteracao(Timestamp dataAlteracao) {
		this.dataAlteracao = dataAlteracao;
	}
}
