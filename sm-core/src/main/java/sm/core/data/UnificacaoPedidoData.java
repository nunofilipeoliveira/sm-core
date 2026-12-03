package sm.core.data;

import java.util.Map;

/** Pedido de unificacao: so escolhas, nunca valores (o servidor aplica-as as fichas lidas com lock). */
public class UnificacaoPedidoData {
	/** coluna -> "P" (principal), "S" (secundario) ou "JUNTAR" (so observacoes); em falta = sugestao. */
	public Map<String, String> campos;
	/** Com as duas contas: "P" (omissao) ou "S". */
	public String contaFica;
	public boolean confirmacao;

	public UnificacaoPedidoData() {
	}
}
