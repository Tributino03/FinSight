package dev.Tributino.FinSight.service;

import jakarta.mail.Message;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mail.MailSendException;
import org.springframework.mail.javamail.JavaMailSender;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class EmailServiceTest {

    private static final String FROM_ADDRESS = "no-reply@finsight.dev";
    private static final String RESET_BASE_URL = "http://localhost:3000/reset-password";
    private static final String RAW_TOKEN = "secretTokenValue123456789";
    private static final String FORGOT_URL = "http://localhost:3000/forgot-password";

    @Mock
    private JavaMailSender mailSender;

    private EmailService emailService;

    @BeforeEach
    void setUp() {
        emailService = new EmailService(mailSender, FROM_ADDRESS, RESET_BASE_URL, FORGOT_URL);
        when(mailSender.createMimeMessage()).thenReturn(new MimeMessage((Session) null));
    }

    private record ExtractedContent(String plainText, String html) {
    }

    private ExtractedContent extractContent(MimeMessage message) throws Exception {
        message.saveChanges();
        StringBuilder plain = new StringBuilder();
        StringBuilder html = new StringBuilder();
        collectParts(message, plain, html);
        return new ExtractedContent(plain.toString(), html.toString());
    }

    private void collectParts(Part part, StringBuilder plain, StringBuilder html) throws Exception {
        Object content = part.getContent();
        if (content instanceof Multipart multipart) {
            for (int i = 0; i < multipart.getCount(); i++) {
                collectParts(multipart.getBodyPart(i), plain, html);
            }
        } else if (part.isMimeType("text/plain")) {
            plain.append(content);
        } else if (part.isMimeType("text/html")) {
            html.append(content);
        }
    }

    @Test
    @DisplayName("Should build MimeMessage with expected headers, fragment link, TTL and masked log")
    void sendsEmailWithExpectedHeadersFragmentLinkAndMaskedLog(CapturedOutput output) throws Exception {
        emailService.sendPasswordResetEmail("joao@x.com", RAW_TOKEN, Duration.ofMinutes(15));

        ArgumentCaptor<MimeMessage> messageCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(messageCaptor.capture());

        MimeMessage sentMessage = messageCaptor.getValue();
        assertThat(sentMessage.getFrom())
                .extracting(address -> ((InternetAddress) address).getAddress())
                .containsExactly(FROM_ADDRESS);
        assertThat(sentMessage.getRecipients(Message.RecipientType.TO))
                .extracting(address -> ((InternetAddress) address).getAddress())
                .containsExactly("joao@x.com");
        assertThat(sentMessage.getSubject()).isEqualTo("FinSight — Redefinição de senha");

        ExtractedContent content = extractContent(sentMessage);
        String expectedLink = RESET_BASE_URL + "#token=" + RAW_TOKEN;

        assertThat(content.plainText())
                .contains(expectedLink)
                .doesNotContain("?token=")
                .contains("15 minutos");

        assertThat(content.html())
                .contains("href=\"" + expectedLink + "\"")
                .doesNotContain("?token=")
                .contains("<strong>15 minutos</strong>");

        assertThat(output.getOut())
                .contains("j***@x.com")
                .doesNotContain("joao@x.com")
                .doesNotContain(RAW_TOKEN);
    }

    @Test
    @DisplayName("Should render dynamic TTL minutes rather than a hardcoded value")
    void rendersDynamicTtlMinutes() throws Exception {
        emailService.sendPasswordResetEmail("joao@x.com", RAW_TOKEN, Duration.ofMinutes(30));

        ArgumentCaptor<MimeMessage> messageCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(messageCaptor.capture());

        ExtractedContent content = extractContent(messageCaptor.getValue());
        assertThat(content.plainText()).contains("30 minutos").doesNotContain("15 minutos");
        assertThat(content.html()).contains("<strong>30 minutos</strong>").doesNotContain("15 minutos");
    }

    @Test
    @DisplayName("Should throw IllegalStateException and log masked email without token when send fails")
    void throwsIllegalStateExceptionWithoutLeakingTokenOnSendFailure(CapturedOutput output) {
        doThrow(new MailSendException("SMTP server unreachable"))
                .when(mailSender)
                .send(any(MimeMessage.class));

        assertThatThrownBy(() ->
                emailService.sendPasswordResetEmail("joao@x.com", RAW_TOKEN, Duration.ofMinutes(15))
        )
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Could not send password reset email");

        assertThat(output.getOut())
                .contains("Failed to send password reset email to j***@x.com")
                .doesNotContain("joao@x.com")
                .doesNotContain(RAW_TOKEN);
    }

    @Test
    @DisplayName("Should mask single-character local part email as *** in logs")
    void masksSingleCharacterLocalPartEmail(CapturedOutput output) {
        emailService.sendPasswordResetEmail("a@x.com", RAW_TOKEN, Duration.ofMinutes(15));

        assertThat(output.getOut())
                .contains("Password reset email dispatched to ***")
                .doesNotContain("a@x.com")
                .doesNotContain(RAW_TOKEN);
    }

    @Nested
    @DisplayName("sendWelcomeEmail")
    class WelcomeEmail {

        @Test
        @DisplayName("Should send to the recipient with the expected sender, subject and the user's name")
        void sendsWelcomeWithExpectedHeadersAndName() throws Exception {
            emailService.sendWelcomeEmail("joao@x.com", "João");

            ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
            verify(mailSender).send(captor.capture());
            MimeMessage sent = captor.getValue();

            assertThat(sent.getFrom())
                    .extracting(address -> ((InternetAddress) address).getAddress())
                    .containsExactly(FROM_ADDRESS);
            assertThat(sent.getRecipients(Message.RecipientType.TO))
                    .extracting(address -> ((InternetAddress) address).getAddress())
                    .containsExactly("joao@x.com");
            assertThat(sent.getSubject()).isEqualTo("FinSight — Bem-vindo(a)");

            ExtractedContent content = extractContent(sent);
            assertThat(content.plainText()).contains("João");
            assertThat(content.html()).contains("Jo&atilde;o");
        }

        @Test
        @DisplayName("Should HTML-escape the user-controlled name in the HTML body")
        void escapesNameInHtmlBody() throws Exception {
            emailService.sendWelcomeEmail("joao@x.com", "<script>alert(1)</script>");

            ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
            verify(mailSender).send(captor.capture());

            ExtractedContent content = extractContent(captor.getValue());
            assertThat(content.html())
                    .doesNotContain("<script>")
                    .contains("&lt;script&gt;");
        }

        @Test
        @DisplayName("Should log only the masked email when the message is sent")
        void logsMaskedEmailOnSuccess(CapturedOutput output) {
            emailService.sendWelcomeEmail("joao@x.com", "João");

            assertThat(output.getOut())
                    .contains("Sent welcome email to j***@x.com")
                    .doesNotContain("joao@x.com");
        }

        @Test
        @DisplayName("Should throw IllegalStateException and log the masked email when send fails")
        void throwsWhenSendFails(CapturedOutput output) {
            doThrow(new MailSendException("SMTP server unreachable"))
                    .when(mailSender).send(any(MimeMessage.class));

            assertThatThrownBy(() -> emailService.sendWelcomeEmail("joao@x.com", "João"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Could not send welcome email");

            assertThat(output.getOut())
                    .contains("Failed to send welcome email to j***@x.com")
                    .doesNotContain("joao@x.com");
        }
    }

    @Nested
    @DisplayName("sendAccountAlreadyExistsEmail")
    class AccountAlreadyExistsEmail {

        @Test
        @DisplayName("Should send to the owner with the expected sender and subject")
        void sendsNoticeWithExpectedHeaders() throws Exception {
            emailService.sendAccountAlreadyExistsEmail("joao@x.com");

            ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
            verify(mailSender).send(captor.capture());
            MimeMessage sent = captor.getValue();

            assertThat(sent.getFrom())
                    .extracting(address -> ((InternetAddress) address).getAddress())
                    .containsExactly(FROM_ADDRESS);
            assertThat(sent.getRecipients(Message.RecipientType.TO))
                    .extracting(address -> ((InternetAddress) address).getAddress())
                    .containsExactly("joao@x.com");
            assertThat(sent.getSubject()).isEqualTo("FinSight — Tentativa de cadastro com seu e-mail");
        }

        @Test
        @DisplayName("Should point the owner to password recovery without including any link")
        void pointsToPasswordRecoveryWithoutLinks() throws Exception {
            emailService.sendAccountAlreadyExistsEmail("joao@x.com");

            ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
            verify(mailSender).send(captor.capture());

            ExtractedContent content = extractContent(captor.getValue());
            assertThat(content.plainText()).contains("Esqueci minha senha").doesNotContain("http");
            assertThat(content.html()).contains("Esqueci minha senha").doesNotContain("http");
        }

        @Test
        @DisplayName("Should log only the masked email when the message is sent")
        void logsMaskedEmailOnSuccess(CapturedOutput output) {
            emailService.sendAccountAlreadyExistsEmail("joao@x.com");

            assertThat(output.getOut())
                    .contains("Sent account-already-exists email to j***@x.com")
                    .doesNotContain("joao@x.com");
        }

        @Test
        @DisplayName("Should throw IllegalStateException and log the masked email when send fails")
        void throwsWhenSendFails(CapturedOutput output) {
            doThrow(new MailSendException("SMTP server unreachable"))
                    .when(mailSender).send(any(MimeMessage.class));

            assertThatThrownBy(() -> emailService.sendAccountAlreadyExistsEmail("joao@x.com"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Could not send account-already-exists email");

            assertThat(output.getOut())
                    .contains("Failed to send account-already-exists email to j***@x.com")
                    .doesNotContain("joao@x.com");
        }
    }

    @Nested
    @DisplayName("sendPasswordChangeAlertEmail")
    class PasswordChangeAlertEmail {

        @Test
        @DisplayName("Should send to the owner with the forgot-password link and no token")
        void sendsAlertWithForgotLinkAndNoToken() throws Exception {
            emailService.sendPasswordChangeAlertEmail("joao@x.com", "João");

            ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
            verify(mailSender).send(captor.capture());
            MimeMessage sent = captor.getValue();

            assertThat(sent.getRecipients(Message.RecipientType.TO))
                    .extracting(a -> ((InternetAddress) a).getAddress())
                    .containsExactly("joao@x.com");
            assertThat(sent.getSubject()).isEqualTo("FinSight — Atividade suspeita na sua conta");

            ExtractedContent content = extractContent(sent);
            assertThat(content.plainText()).contains(FORGOT_URL).doesNotContain("token=");
            assertThat(content.html()).contains("href=\"" + FORGOT_URL + "\"").doesNotContain("token=");
        }

        @Test
        @DisplayName("Should HTML-escape the user-controlled name")
        void escapesName() throws Exception {
            emailService.sendPasswordChangeAlertEmail("joao@x.com", "<script>alert(1)</script>");

            ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
            verify(mailSender).send(captor.capture());

            assertThat(extractContent(captor.getValue()).html())
                    .doesNotContain("<script>")
                    .contains("&lt;script&gt;");
        }

        @Test
        @DisplayName("Should log only the masked email")
        void logsMaskedEmail(CapturedOutput output) {
            emailService.sendPasswordChangeAlertEmail("joao@x.com", "João");

            assertThat(output.getOut())
                    .contains("Sent password-change alert email to j***@x.com")
                    .doesNotContain("joao@x.com");
        }

        @Test
        @DisplayName("Should throw IllegalStateException and log the masked email when send fails")
        void throwsWhenSendFails(CapturedOutput output) {
            doThrow(new MailSendException("SMTP server unreachable"))
                    .when(mailSender).send(any(MimeMessage.class));

            assertThatThrownBy(() -> emailService.sendPasswordChangeAlertEmail("joao@x.com", "João"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("Could not send password-change alert email");

            assertThat(output.getOut()).doesNotContain("joao@x.com");
        }
    }
}