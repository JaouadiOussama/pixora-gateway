package io.github.jaouadioussama.pixora.gateway.media;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The allow-list of the objects the gateway serves (ADR-0030, section 7). It reads the path as the
 * client sent it: an allowed one never needs percent-encoding, so any {@code %} is refused.
 */
final class MediaKey {

  private static final String UUID_V7 =
      "([0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12})";
  private static final Pattern PROFILE =
      Pattern.compile("/media/profiles/" + UUID_V7 + "/(400|128)\\.jpg");
  private static final Pattern POST =
      Pattern.compile("/media/posts/" + UUID_V7 + "/([0-9])-(1080|320)\\.jpg");

  private MediaKey() {}

  /** The object's key, built from the matched parts, or empty when the path is not allowed. */
  static Optional<String> fromPath(String path) {
    Matcher profile = PROFILE.matcher(path);
    if (profile.matches()) {
      return Optional.of("profiles/%s/%s.jpg".formatted(profile.group(1), profile.group(2)));
    }
    Matcher post = POST.matcher(path);
    if (post.matches()) {
      return Optional.of(
          "posts/%s/%s-%s.jpg".formatted(post.group(1), post.group(2), post.group(3)));
    }
    return Optional.empty();
  }
}
