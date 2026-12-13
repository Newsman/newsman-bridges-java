package app.newsman.bridge.springboot;

import org.springframework.boot.autoconfigure.condition.ConditionMessage;
import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;
import org.springframework.util.StringUtils;

/**
 * Matches when a setting holds text. {@code @ConditionalOnProperty} also matches an empty value,
 * which is what {@code newsman.api-key=${NEWSMAN_API_KEY:}} gives when the variable is not set.
 */
abstract class TextPropertyCondition extends SpringBootCondition {
  private final String property;

  TextPropertyCondition(String property) {
    this.property = property;
  }

  @Override
  public ConditionOutcome getMatchOutcome(
      ConditionContext context, AnnotatedTypeMetadata metadata) {
    ConditionMessage.Builder message = ConditionMessage.forCondition("NewsMAN setting");
    // Only whether it is set: the value may be a secret and must not reach the report.
    if (StringUtils.hasText(context.getEnvironment().getProperty(property))) {
      return ConditionOutcome.match(message.because(property + " is set"));
    }
    return ConditionOutcome.noMatch(message.because(property + " is not set"));
  }

  /** {@code newsman.list-id} is set. */
  static final class ListId extends TextPropertyCondition {
    ListId() {
      super("newsman.list-id");
    }
  }

  /** {@code newsman.webhook.secret} is set. */
  static final class WebhookSecret extends TextPropertyCondition {
    WebhookSecret() {
      super("newsman.webhook.secret");
    }
  }
}
