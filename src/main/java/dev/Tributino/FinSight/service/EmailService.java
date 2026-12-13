package dev.Tributino.FinSight.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.time.Duration;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String resetPasswordBaseUrl;
    private final String forgotPasswordUrl;

    public EmailService(
            JavaMailSender mailSender,
            @Value("${app.mail.from}") String fromAddress,
            @Value("${app.frontend.reset-password-url}") String resetPasswordBaseUrl,
            @Value("${app.frontend.forgot-password-url}") String forgotPasswordUrl
    ) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.resetPasswordBaseUrl = resetPasswordBaseUrl;
        this.forgotPasswordUrl = forgotPasswordUrl;
    }

    public void sendPasswordResetEmail(String toEmail, String rawToken, Duration ttl) {
        String resetLink = UriComponentsBuilder.fromUriString(resetPasswordBaseUrl)
                .fragment("token=" + rawToken)
                .toUriString();

        long expiresInMinutes = ttl.toMinutes();
        String subject = "FinSight — Redefinição de senha";
        String plainText = buildPlainTextBody(resetLink, expiresInMinutes);
        String htmlBody = buildHtmlBody(resetLink, expiresInMinutes);

        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    message,
                    MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(plainText, htmlBody);

            mailSender.send(message);
            log.info("Password reset email dispatched to {}", maskEmail(toEmail));
        } catch (MessagingException | MailException ex) {
            log.error("Failed to send password reset email to {}", maskEmail(toEmail), ex);
            throw new IllegalStateException("Could not send password reset email", ex);
        }
    }

    private String buildPlainTextBody(String resetLink, long expiresInMinutes) {
        return """
                Recebemos uma solicitação para redefinir a senha da sua conta FinSight.
                Acesse o link abaixo para criar uma nova senha (válido por %d minutos):

                %s

                Se você não solicitou essa alteração, ignore este e-mail.
                """.formatted(expiresInMinutes, resetLink);
    }

    private String buildHtmlBody(String resetLink, long expiresInMinutes) {
        return """
                <div style="font-family: Arial, sans-serif; max-width: 520px; margin: 0 auto; color: #1f2937;">
                    <h2>Redefinição de senha</h2>
                    <p>Recebemos uma solicitação para redefinir a senha da sua conta <strong>FinSight</strong>.</p>
                    <p>Clique no botão abaixo para cadastrar uma nova senha. Este link expira em <strong>%d minutos</strong> e só pode ser utilizado uma única vez:</p>
                    <p style="margin: 24px 0;">
                        <a href="%s"
                           style="background-color: #111827; color: #ffffff; padding: 12px 20px; text-decoration: none; border-radius: 6px; display: inline-block;">
                            Redefinir minha senha
                        </a>
                    </p>
                    <p style="font-size: 12px; color: #6b7280;">
                        Se você não solicitou esta alteração, nenhuma ação é necessária.
                    </p>
                </div>
                """.formatted(expiresInMinutes, resetLink);
    }

    @Async
    public void sendWelcomeEmail(String toEmail, String name) {
        String plainText = """
            Olá, %s!

            Sua conta FinSight foi criada com sucesso.
            Você já pode entrar com o e-mail e a senha que cadastrou.
            """.formatted(name);

        String htmlBody = """
            <div style="font-family: Arial, sans-serif; max-width: 520px; margin: 0 auto; color: #1f2937;">
                <h2>Bem-vindo(a) ao FinSight</h2>
                <p>Olá, <strong>%s</strong>!</p>
                <p>Sua conta foi criada com sucesso. Você já pode entrar com o e-mail e a senha que cadastrou.</p>
            </div>
            """.formatted(HtmlUtils.htmlEscape(name));

        deliver(toEmail, "FinSight — Bem-vindo(a)", plainText, htmlBody, "welcome email");
    }

    @Async
    public void sendAccountAlreadyExistsEmail(String toEmail) {
        String plainText = """
            Alguém tentou criar uma conta FinSight com este e-mail, mas ele já está cadastrado.

            Se foi você, use a opção "Esqueci minha senha" na tela de login.
            Se não foi você, ignore este e-mail. Nenhuma alteração foi feita na sua conta.
            """;

        String htmlBody = """
            <div style="font-family: Arial, sans-serif; max-width: 520px; margin: 0 auto; color: #1f2937;">
                <h2>Tentativa de cadastro</h2>
                <p>Alguém tentou criar uma conta <strong>FinSight</strong> com este e-mail, mas ele já está cadastrado.</p>
                <p>Se foi você, use a opção <strong>"Esqueci minha senha"</strong> na tela de login.</p>
                <p style="font-size: 12px; color: #6b7280;">
                    Se não foi você, ignore este e-mail. Nenhuma alteração foi feita na sua conta.
                </p>
            </div>
            """;

        deliver(toEmail, "FinSight — Tentativa de cadastro com seu e-mail", plainText, htmlBody,
                "account-already-exists email");
    }

    @Async
    public void sendPasswordChangeAlertEmail(String toEmail, String name) {
        String plainText = """
        Olá, %s!

        Detectamos várias tentativas de alterar a senha da sua conta FinSight com a senha atual incorreta.
        Se não foi você, redefina sua senha agora para encerrar todas as sessões ativas:

        %s

        Se foi você, pode ignorar este e-mail.
        """.formatted(name, forgotPasswordUrl);

        String htmlBody = """
        <div style="font-family: Arial, sans-serif; max-width: 520px; margin: 0 auto; color: #1f2937;">
            <h2>Atividade suspeita na sua conta</h2>
            <p>Olá, <strong>%s</strong>!</p>
            <p>Detectamos várias tentativas de alterar a senha da sua conta com a senha atual incorreta.</p>
            <p>Se não foi você, redefina sua senha agora. Isso encerra todas as sessões ativas.</p>
            <p style="margin: 24px 0;">
                <a href="%s" style="background-color: #111827; color: #ffffff; padding: 12px 20px; text-decoration: none; border-radius: 6px; display: inline-block;">
                    Redefinir minha senha
                </a>
            </p>
            <p style="font-size: 12px; color: #6b7280;">Se foi você, pode ignorar este e-mail.</p>
        </div>
        """.formatted(HtmlUtils.htmlEscape(name), forgotPasswordUrl);

        deliver(toEmail, "FinSight — Atividade suspeita na sua conta", plainText, htmlBody,
                "password-change alert email");
    }

    private void deliver(String toEmail, String subject, String plainText, String htmlBody, String description) {
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(
                    message,
                    MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                    StandardCharsets.UTF_8.name()
            );

            helper.setFrom(fromAddress);
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(plainText, htmlBody);

            mailSender.send(message);
            log.info("Sent {} to {}", description, maskEmail(toEmail));
        } catch (MessagingException | MailException ex) {
            log.error("Failed to send {} to {}", description, maskEmail(toEmail), ex);
            throw new IllegalStateException("Could not send " + description, ex);
        }
    }

    private String maskEmail(String email) {
        int atIndex = email.indexOf('@');
        if (atIndex <= 1) {
            return "***";
        }
        return email.charAt(0) + "***" + email.substring(atIndex);
    }
}