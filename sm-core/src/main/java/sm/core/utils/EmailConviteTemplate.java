package sm.core.utils;

import org.springframework.web.util.HtmlUtils;

/**
 * HTML comum dos emails de convite e de ativacao de conta (LoginHelper).
 * Layout em tabelas com CSS inline (Gmail, Outlook, telemovel). As imagens vao
 * inline por CID (EmailService), a partir de resources/email.
 */
public final class EmailConviteTemplate {

	/** Content-ID do logotipo SM (email/sm.png, 240x82, mostrado a 120x41). */
	public static final String CID_SM = "sm-logo";
	/** Content-ID do logotipo do clube (email/clube-&lt;tenant&gt;.png, 160x160, mostrado a 80x80). */
	public static final String CID_CLUBE = "clube-logo";
	public static final String LOGO_SM = "email/sm.png";

	private static final String COR = "#1d5fa8";
	private static final String FONTE = "-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif";

	private EmailConviteTemplate() {
	}

	/** Caminho no classpath do logotipo do clube, pelo nome do tenant; null se o nome nao for seguro. */
	public static String logoClube(String parmTenant) {
		return parmTenant != null && parmTenant.matches("[a-z0-9_-]+") ? "email/clube-" + parmTenant + ".png" : null;
	}

	/**
	 * Monta o email. Todos os parametros sao texto simples e sao escapados aqui,
	 * exceto {@code parmTextoHtml}, que o chamador ja monta escapado.
	 *
	 * @param parmComLogoClube se falso, o cabecalho mostra so o nome do clube
	 */
	public static String convite(String parmClube, boolean parmComLogoClube, String parmPreheader, String parmTitulo,
			String parmTextoHtml, String parmBotao, String parmLink, String parmNota) {
		String clube = HtmlUtils.htmlEscape(parmClube == null ? "" : parmClube);
		String link = HtmlUtils.htmlEscape(parmLink);
		String logoClube = parmComLogoClube
				? "<img src=\"cid:" + CID_CLUBE + "\" width=\"80\" height=\"80\" alt=\"" + clube
						+ "\" style=\"display:block;margin:0 auto 12px auto;width:80px;height:80px;border:0;outline:none;text-decoration:none;\">"
				: "";

		return """
				<!DOCTYPE html>
				<html lang="pt">
				<head>
				<meta charset="UTF-8">
				<meta name="viewport" content="width=device-width, initial-scale=1.0">
				<meta name="x-apple-disable-message-reformatting">
				<title>%1$s</title>
				</head>
				<body style="margin:0;padding:0;background-color:#eef1f5;">
				<div style="display:none;max-height:0;max-width:0;overflow:hidden;mso-hide:all;font-size:1px;line-height:1px;color:#eef1f5;opacity:0;">%2$s</div>
				<table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0" bgcolor="#eef1f5" style="background-color:#eef1f5;">
				<tr><td align="center" style="padding:24px 12px;">
				<table role="presentation" width="600" cellpadding="0" cellspacing="0" border="0" style="width:100%%;max-width:600px;">
				<tr><td bgcolor="#ffffff" style="background-color:#ffffff;border-top:4px solid %9$s;border-radius:12px;padding:32px 32px 28px 32px;font-family:%10$s;">
				<table role="presentation" width="100%%" cellpadding="0" cellspacing="0" border="0">
				<tr><td align="center" style="padding:0 0 24px 0;border-bottom:1px solid #e5e7eb;">
				%3$s<div style="font-family:%10$s;font-size:13px;line-height:18px;font-weight:bold;letter-spacing:2px;text-transform:uppercase;color:#6b7280;">%4$s</div>
				</td></tr>
				<tr><td style="padding:28px 0 0 0;font-family:%10$s;">
				<h1 style="margin:0 0 16px 0;font-family:%10$s;font-size:22px;line-height:30px;font-weight:bold;color:#111827;">%1$s</h1>
				<p style="margin:0 0 28px 0;font-family:%10$s;font-size:16px;line-height:26px;color:#374151;">%5$s</p>
				</td></tr>
				<tr><td align="center" style="padding:0 0 28px 0;">
				<table role="presentation" cellpadding="0" cellspacing="0" border="0" align="center">
				<tr><td align="center" bgcolor="%9$s" style="background-color:%9$s;border-radius:8px;">
				<a href="%6$s" target="_blank" style="display:inline-block;background-color:%9$s;border:solid %9$s;border-width:14px 36px;border-radius:8px;font-family:%10$s;font-size:17px;line-height:22px;font-weight:bold;color:#ffffff;text-decoration:none;">%7$s</a>
				</td></tr>
				</table>
				</td></tr>
				<tr><td style="font-family:%10$s;">
				<p style="margin:0 0 6px 0;font-size:13px;line-height:20px;color:#6b7280;">Se o botão não funcionar, copie e cole este endereço no browser:</p>
				<p style="margin:0 0 20px 0;font-size:13px;line-height:20px;word-break:break-all;"><a href="%6$s" target="_blank" style="color:%9$s;text-decoration:underline;">%6$s</a></p>
				<p style="margin:0 0 20px 0;font-size:13px;line-height:20px;color:#6b7280;">Este link é pessoal e deixa de ser válido depois de ativar a conta.</p>
				<p style="margin:0;padding:16px 0 0 0;border-top:1px solid #e5e7eb;font-size:13px;line-height:20px;color:#6b7280;">%8$s</p>
				</td></tr>
				</table>
				</td></tr>
				<tr><td align="center" style="padding:28px 12px 8px 12px;font-family:%10$s;">
				<img src="cid:%11$s" width="120" height="41" alt="SM - Sports Manager" style="display:block;margin:0 auto 10px auto;width:120px;height:41px;border:0;outline:none;text-decoration:none;font-size:14px;color:#6b7280;">
				<p style="margin:0 0 4px 0;font-size:13px;line-height:20px;font-weight:bold;color:#4b5563;">SM - Sports Manager</p>
				<p style="margin:0;font-size:12px;line-height:18px;color:#9ca3af;">Este email foi enviado automaticamente, por favor não responda.</p>
				</td></tr>
				</table>
				</td></tr>
				</table>
				</body>
				</html>
				""".formatted(HtmlUtils.htmlEscape(parmTitulo), HtmlUtils.htmlEscape(parmPreheader), logoClube, clube,
				parmTextoHtml, link, HtmlUtils.htmlEscape(parmBotao), HtmlUtils.htmlEscape(parmNota), COR, FONTE,
				CID_SM);
	}
}
