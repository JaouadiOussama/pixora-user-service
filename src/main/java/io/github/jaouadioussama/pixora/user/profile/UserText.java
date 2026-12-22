package io.github.jaouadioussama.pixora.user.profile;

import java.text.BreakIterator;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * Text a user types, cleaned and checked as ADR-0029 says: {@link #clean} is its steps 1 to 3 and
 * {@link #check}, which runs on the cleaned text, steps 4 to 6.
 */
final class UserText {

  /** Whether the field allows line breaks. */
  enum Lines {
    SINGLE,
    MULTI
  }

  /** Why a text is refused; the names are the field error codes of the API. */
  enum Problem {
    TOO_LONG,
    INVALID_CHARACTERS
  }

  /** How many code points a field stores at most, per character of its limit. */
  private static final int CODE_POINTS_PER_CHARACTER = 10;

  /** Not {@code String.strip()}, which keeps the no-break spaces. All of them are in the BMP. */
  private static final Pattern WHITE_SPACE = Pattern.compile("\\p{IsWhite_Space}");

  private UserText() {}

  /** Returns the text to check and store, or {@code null} when the field has no value. */
  static @Nullable String clean(@Nullable String text, Lines lines) {
    if (text == null) {
      return null;
    }
    String normalized =
        lines == Lines.MULTI ? text.replace("\r\n", "\n").replace('\r', '\n') : text;
    String trimmed = trim(normalized);
    return trimmed.isEmpty() ? null : trimmed;
  }

  /** Returns what is wrong with a cleaned text, or {@code null} when it can be stored. */
  static @Nullable Problem check(String cleaned, int limit, Lines lines) {
    if (cleaned.codePoints().anyMatch(codePoint -> isRejected(codePoint, lines))) {
      return Problem.INVALID_CHARACTERS;
    }
    boolean overTheCap =
        cleaned.codePointCount(0, cleaned.length()) > limit * CODE_POINTS_PER_CHARACTER;
    return overTheCap || graphemeClusters(cleaned) > limit ? Problem.TOO_LONG : null;
  }

  // A loop rather than an anchored regex, which takes quadratic time on long runs of spaces.
  private static String trim(String text) {
    int start = 0;
    int end = text.length();
    while (start < end && isWhiteSpace(text, start)) {
      start++;
    }
    while (end > start && isWhiteSpace(text, end - 1)) {
      end--;
    }
    return text.substring(start, end);
  }

  private static boolean isWhiteSpace(String text, int index) {
    return WHITE_SPACE.matcher(text).region(index, index + 1).matches();
  }

  private static boolean isRejected(int codePoint, Lines lines) {
    if (codePoint == '\n') {
      return lines == Lines.SINGLE;
    }
    int type = Character.getType(codePoint);
    return type == Character.CONTROL
        // codePoints() joins the pairs, so a surrogate seen here is unpaired.
        || type == Character.SURROGATE
        || type == Character.LINE_SEPARATOR
        || type == Character.PARAGRAPH_SEPARATOR
        // The bidi embeddings and overrides, then the isolates.
        || (codePoint >= 0x202A && codePoint <= 0x202E)
        || (codePoint >= 0x2066 && codePoint <= 0x2069);
  }

  // Extended grapheme clusters: what a person sees as one character.
  private static int graphemeClusters(String text) {
    BreakIterator boundaries = BreakIterator.getCharacterInstance(Locale.ROOT);
    boundaries.setText(text);
    int count = 0;
    while (boundaries.next() != BreakIterator.DONE) {
      count++;
    }
    return count;
  }
}
