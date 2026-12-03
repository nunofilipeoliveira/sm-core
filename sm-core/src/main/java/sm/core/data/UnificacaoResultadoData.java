package sm.core.data;

import java.util.ArrayList;
import java.util.List;

/** Resultado de uma unificacao gravada. */
public class UnificacaoResultadoData {
	public int idPrincipal;
	public int idSecundario;
	public List<UnificacaoPreviewData.Contagem> contagens = new ArrayList<>();
	/** null = sem aviso; texto quando a foto nao foi copiada (a unificacao fica gravada). */
	public String avisoFoto;

	public UnificacaoResultadoData() {
	}
}
