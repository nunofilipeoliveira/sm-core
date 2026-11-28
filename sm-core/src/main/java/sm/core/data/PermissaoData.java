package sm.core.data;

/**
 * Permissao de um perfil no tenant (PermissaoWS). Em getPermissoes e no corpo de
 * setPermissoesPerfil so vem codigo e ativo; requer e o codigo de que depende (R6) ou null.
 */
public class PermissaoData {

	private String codigo;
	private String nome;
	private String descricao;
	private boolean ativo;
	private boolean omissao;
	private String requer;

	public PermissaoData() {
	}

	public String getCodigo() {
		return codigo;
	}

	public void setCodigo(String codigo) {
		this.codigo = codigo;
	}

	public String getNome() {
		return nome;
	}

	public void setNome(String nome) {
		this.nome = nome;
	}

	public String getDescricao() {
		return descricao;
	}

	public void setDescricao(String descricao) {
		this.descricao = descricao;
	}

	public boolean isAtivo() {
		return ativo;
	}

	public void setAtivo(boolean ativo) {
		this.ativo = ativo;
	}

	public boolean isOmissao() {
		return omissao;
	}

	public void setOmissao(boolean omissao) {
		this.omissao = omissao;
	}

	public String getRequer() {
		return requer;
	}

	public void setRequer(String requer) {
		this.requer = requer;
	}
}
