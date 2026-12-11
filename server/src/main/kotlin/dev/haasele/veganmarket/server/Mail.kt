package dev.haasele.veganmarket.server

import jakarta.mail.Authenticator
import jakarta.mail.Message
import jakarta.mail.PasswordAuthentication
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Properties

/** Versand von E-Mails (nur für "Passwort vergessen"). Austauschbar für Tests. */
interface Mailer {
    suspend fun send(to: String, subject: String, text: String)
}

/** SMTP über Jakarta Mail. [security]: "starttls" (Standard, Port 587), "ssl" (Port 465) oder "none" (nur für lokale Tests). */
class SmtpMailer(
    private val host: String, private val port: Int, private val user: String?, private val password: String?,
    private val from: String, private val security: String = "starttls",
) : Mailer {
    private val session: Session = Session.getInstance(Properties().apply {
        put("mail.smtp.host", host); put("mail.smtp.port", port.toString())
        put("mail.smtp.connectiontimeout", "10000"); put("mail.smtp.timeout", "15000"); put("mail.smtp.writetimeout", "15000")
        when (security) {
            "ssl" -> { put("mail.smtp.ssl.enable", "true"); put("mail.smtp.ssl.checkserveridentity", "true") }
            "none" -> {}
            else -> { put("mail.smtp.starttls.enable", "true"); put("mail.smtp.starttls.required", "true"); put("mail.smtp.ssl.checkserveridentity", "true") }
        }
        if (user != null) put("mail.smtp.auth", "true")
    }, if (user != null) object : Authenticator() { override fun getPasswordAuthentication() = PasswordAuthentication(user, password ?: "") } else null)

    override suspend fun send(to: String, subject: String, text: String) = withContext(Dispatchers.IO) {
        // Empfänger ist eine geprüfte Adresse (EMAIL-Regex, keine Zeilenumbrüche), Betreff ist fest: kein Header-Einschleusen
        require(to.none { it == '\r' || it == '\n' || it == ',' || it == ';' || it == '<' || it == '>' })
        val msg = MimeMessage(session).apply {
            setFrom(InternetAddress(this@SmtpMailer.from)); addRecipient(Message.RecipientType.TO, InternetAddress(to, false))
            setSubject(subject, "UTF-8"); setText(text, "UTF-8")
        }
        Transport.send(msg)
    }
}

/** Nur für die Entwicklung: schreibt die Mail ins Log (enthält Zurücksetzen-Links – nie in Produktion). */
class LogMailer : Mailer {
    override suspend fun send(to: String, subject: String, text: String) { println("--- MAIL (MAIL_MODE=log) an $to: $subject\n$text\n---") }
}

object MailFactory {
    fun fromEnv(): Mailer? {
        if (System.getenv("MAIL_MODE") == "log") return LogMailer()
        val host = System.getenv("SMTP_HOST")?.takeIf { it.isNotBlank() } ?: return null
        val from = System.getenv("SMTP_FROM")?.takeIf { it.isNotBlank() } ?: return null
        val security = (System.getenv("SMTP_SECURITY") ?: "starttls").lowercase()
        val port = System.getenv("SMTP_PORT")?.toIntOrNull() ?: if (security == "ssl") 465 else 587
        return SmtpMailer(host, port, System.getenv("SMTP_USER")?.takeIf { it.isNotBlank() }, System.getenv("SMTP_PASSWORD"), from, security)
    }
}
