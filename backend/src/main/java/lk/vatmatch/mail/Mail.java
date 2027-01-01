package lk.vatmatch.mail;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import lk.vatmatch.common.EmailAddresses;
import lk.vatmatch.common.LoggedErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Sends plain text emails over SMTP (docs/design.md "Accounts and sign-in"). A message leaves after
 * the transaction that wanted it was committed, and on a thread of its own, so the time of an
 * answer says nothing about the address. A failure leaves a log line without the address. The
 * person can ask again, so nothing is kept to try later.
 */
@Component
public class Mail implements DisposableBean {

  private static final Logger log = LoggerFactory.getLogger(Mail.class);

  /** Null when no mail server is set. */
  private final JavaMailSender sender;

  private final String from;
  private final Executor outbox;

  /** The mail server is set with Spring's own spring.mail.* settings, and is optional for now. */
  @Autowired
  Mail(
      ObjectProvider<JavaMailSender> sender,
      @Value("${spring.mail.host:}") String host,
      @Value("${vatmatch.mail.from:}") String from) {
    this(host.isBlank() ? null : sender.getObject(), from.strip(), threads());
  }

  Mail(JavaMailSender sender, String from, Executor outbox) {
    if (sender != null && !EmailAddresses.isOne(from)) {
      throw new IllegalStateException(
          "The setting VATMATCH_MAIL_FROM is missing or is not an email address.");
    }
    this.sender = sender;
    this.from = from;
    this.outbox = outbox;
  }

  /**
   * Two threads, and room for the messages that wait. It is not a bean, so that it does not replace
   * the executor that Spring Boot makes for the application.
   */
  private static ThreadPoolTaskExecutor threads() {
    var threads = new ThreadPoolTaskExecutor();
    threads.setCorePoolSize(2);
    threads.setQueueCapacity(200);
    threads.setThreadNamePrefix("mail-");
    threads.setWaitForTasksToCompleteOnShutdown(true);
    threads.setAwaitTerminationSeconds(10);
    threads.initialize();
    return threads;
  }

  /** Whether a mail server is set, so that a message has somewhere to go. */
  public boolean isSetUp() {
    return sender != null;
  }

  /**
   * Returns at once. Inside a transaction the message leaves only after the commit, and not at all
   * after a rollback.
   */
  public void send(String to, String subject, String text) {
    if (!TransactionSynchronizationManager.isSynchronizationActive()) {
      post(to, subject, text);
      return;
    }
    TransactionSynchronizationManager.registerSynchronization(
        new TransactionSynchronization() {
          @Override
          public void afterCommit() {
            post(to, subject, text);
          }
        });
  }

  private void post(String to, String subject, String text) {
    if (sender == null) {
      log.warn("An email was not sent, because no mail server is set.");
      return;
    }
    try {
      outbox.execute(() -> deliver(to, subject, text));
    } catch (RejectedExecutionException full) {
      log.warn("An email was not sent, because too many are waiting to be sent.");
    }
  }

  private void deliver(String to, String subject, String text) {
    try {
      var message = new SimpleMailMessage();
      message.setFrom(from);
      message.setTo(to);
      message.setSubject(subject);
      message.setText(text);
      sender.send(message);
    } catch (RuntimeException e) {
      // The messages of a mail error name the address, so only the class names are logged (T19).
      log.warn("An email could not be sent.", LoggedErrors.withoutMessages(e));
    }
  }

  @Override
  public void destroy() {
    if (outbox instanceof ThreadPoolTaskExecutor threads) {
      threads.shutdown();
    }
  }
}
