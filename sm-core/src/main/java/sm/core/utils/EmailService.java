package sm.core.utils;

import java.util.Map;

import jakarta.mail.internet.MimeMessage;


import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;

import org.springframework.stereotype.Service;

@Service
public class EmailService {



    @Autowired
    private JavaMailSender mailSender;

    public boolean enviarEmailHtml(String destinatario, String assunto, String htmlCorpo) {
        return enviarEmailHtml(destinatario, assunto, htmlCorpo, Map.of());
    }

    /** Como o anterior, com imagens PNG inline: Content-ID -> caminho no classpath. As que nao existirem sao ignoradas. */
    public boolean enviarEmailHtml(String destinatario, String assunto, String htmlCorpo, Map<String, String> imagensInline) {
        try {
            MimeMessage mensagem = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mensagem, true, "UTF-8");

            helper.setTo(destinatario);
            helper.setSubject(assunto);
            helper.setText(htmlCorpo, true); // true => HTML
            helper.setFrom("geral@sm.com.pt", "Equipa SM");
            // addInline so depois de setText
            for (Map.Entry<String, String> imagem : imagensInline.entrySet()) {
                ClassPathResource recurso = new ClassPathResource(imagem.getValue());
                if (recurso.exists()) {
                    helper.addInline(imagem.getKey(), recurso, "image/png");
                }
            }

            mailSender.send(mensagem);
            return true;
        } catch (Exception e) {
            e.printStackTrace();
            return false;
        }
    }

   

}