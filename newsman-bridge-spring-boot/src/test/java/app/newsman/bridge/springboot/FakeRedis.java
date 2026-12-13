package app.newsman.bridge.springboot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

/**
 * Stands in for Redis in the tests of the rate limiter: it does, step by step, what the Lua
 * script does, on sorted sets kept in memory and a clock the test moves.
 */
final class FakeRedis extends StringRedisTemplate {
  /** One run of the script: the key and the arguments as Redis would get them. */
  record Call(String script, String key, List<String> arguments) {}

  final Map<String, List<Long>> sets = new HashMap<>();
  final Map<String, Long> expiry = new HashMap<>();
  final List<Call> calls = new ArrayList<>();
  long now = 1_700_000_000_000L;

  @Override
  public void afterPropertiesSet() {
    // No connection to check: the fake answers the script itself.
  }

  @Override
  @SuppressWarnings("unchecked")
  public synchronized <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
    List<String> arguments = new ArrayList<>();
    for (Object argument : args) {
      // The template writes every argument as text: anything else would fail in the real one.
      arguments.add((String) argument);
    }
    String key = keys.get(0);
    calls.add(new Call(script.getScriptAsString(), key, arguments));
    long window = Long.parseLong(arguments.get(0));
    int allowed = Integer.parseInt(arguments.get(1));
    long maxWait = Long.parseLong(arguments.get(2));

    List<Long> scores = sets.computeIfAbsent(key, k -> new ArrayList<>());
    scores.removeIf(score -> score <= now - window);
    int count = scores.size();
    long wait = 0;
    if (count >= allowed) {
      wait = Math.max(0, scores.get(count - allowed) + window - now);
      if (wait > maxWait) {
        return (T) Long.valueOf(-wait);
      }
    }
    scores.add(now + wait);
    scores.sort(null);
    expiry.put(key, window + wait + 1000);
    return (T) Long.valueOf(wait);
  }
}
