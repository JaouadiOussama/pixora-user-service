package io.github.jaouadioussama.pixora.user.profile;

import static io.github.jaouadioussama.pixora.user.profile.UserText.Lines.MULTI;
import static io.github.jaouadioussama.pixora.user.profile.UserText.Lines.SINGLE;
import static io.github.jaouadioussama.pixora.user.profile.UserText.Problem.INVALID_CHARACTERS;
import static io.github.jaouadioussama.pixora.user.profile.UserText.Problem.TOO_LONG;
import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;

/** The case table of ADR-0029, which pixora-web tests too, and the limits themselves. */
class UserTextTest {

  private static final String FAMILY = "👩\u200D👩\u200D👧";
  private static final String THUMBS_UP = "👍🏽";

  @Test
  void shouldKeepPlainTextAsItIs() {
    String cleaned = UserText.clean("Sara", SINGLE);

    assertThat(cleaned).isEqualTo("Sara");
    assertThat(UserText.check("Sara", 4, SINGLE)).isNull();
    assertThat(UserText.check("Sara", 3, SINGLE)).isEqualTo(TOO_LONG);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {"  Sara\u00A0", "\u2007\u202F\u3000Sara\u0085", "\t\r\n Sara \u2028\u2029"})
  void shouldTrimEveryUnicodeWhiteSpaceAroundTheText(String text) {
    assertThat(UserText.clean(text, SINGLE)).isEqualTo("Sara");
  }

  @Test
  void shouldKeepInnerSpacesAndCharactersThatAreNotWhiteSpace() {
    assertThat(UserText.clean(" Sara   K \u00A0.", SINGLE)).isEqualTo("Sara   K \u00A0.");
    assertThat(UserText.clean("\uFEFFSara\u200B", SINGLE)).isEqualTo("\uFEFFSara\u200B");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\u00E9",
        "e\u0301",
        THUMBS_UP,
        FAMILY,
        "🇫🇷",
        "🏴\uDB40\uDC67\uDB40\uDC62\uDB40\uDC65\uDB40\uDC6E\uDB40\uDC67\uDB40\uDC7F",
        "1\uFE0F\u20E3",
        "\u0915\u094D\u0937\u093F"
      })
  void shouldCountOneGraphemeClusterAndStoreItAsSent(String text) {
    assertThat(UserText.clean(text, SINGLE)).isEqualTo(text);
    assertThat(UserText.check(text, 1, SINGLE)).isNull();
  }

  @Test
  void shouldStoreAndCountALineBreakAsOneLineFeedWhenTheFieldIsMultiLine() {
    String cleaned = UserText.clean("a\r\nb", MULTI);

    assertThat(cleaned).isEqualTo("a\nb");
    assertThat(UserText.check("a\nb", 3, MULTI)).isNull();
    assertThat(UserText.check("a\nb", 2, MULTI)).isEqualTo(TOO_LONG);
    assertThat(UserText.clean("a\rb\r\r\nc", MULTI)).isEqualTo("a\nb\n\nc");
  }

  @Test
  void shouldRejectALineBreakWhenTheFieldIsSingleLine() {
    assertThat(UserText.check("a\nb", 50, SINGLE)).isEqualTo(INVALID_CHARACTERS);
    assertThat(UserText.check("a\rb", 50, SINGLE)).isEqualTo(INVALID_CHARACTERS);
  }

  @ParameterizedTest
  @EnumSource
  void shouldHaveNoValueWhenNothingIsLeftAfterTrimming(UserText.Lines lines) {
    assertThat(UserText.clean(" \n ", lines)).isNull();
    assertThat(UserText.clean("", lines)).isNull();
    assertThat(UserText.clean(null, lines)).isNull();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "a\u0000",
        "a\tb",
        "a\u007Fb",
        "a\u009Fb",
        "a\u2028b",
        "a\u2029b",
        "Sara\u202A",
        "Sara\u202E",
        "Sara\u2066",
        "Sara\u2069",
        "a\uD83D",
        "\uDC4Da"
      })
  void shouldRejectCharactersThatAreNotAllowed(String text) {
    assertThat(UserText.check(text, 50, SINGLE)).isEqualTo(INVALID_CHARACTERS);
    assertThat(UserText.check(text, 50, MULTI)).isEqualTo(INVALID_CHARACTERS);
  }

  @ParameterizedTest
  @ValueSource(strings = {"a\u200Db", "a\u200Eb", "a\u200Fb", "a\u061Cb", "a\uFE0Fb", "a\u0378b"})
  void shouldAllowJoinersDirectionMarksAndUnassignedCodePoints(String text) {
    assertThat(UserText.check(text, 50, SINGLE)).isNull();
  }

  @Test
  void shouldAcceptFiftyCharactersAndRefuseFiftyOneWhenTheFieldIsSingleLine() {
    assertThat(UserText.check("a".repeat(50), 50, SINGLE)).isNull();
    assertThat(UserText.check("a".repeat(51), 50, SINGLE)).isEqualTo(TOO_LONG);
  }

  @Test
  void shouldCountLineBreaksAndEmojiAsOneCharacterEachAtTheBioLimit() {
    String atTheLimit = (FAMILY + THUMBS_UP + "\n").repeat(49) + "abc";

    assertThat(UserText.check(atTheLimit, 150, MULTI)).isNull();
    assertThat(UserText.check(atTheLimit + "d", 150, MULTI)).isEqualTo(TOO_LONG);
  }

  @Test
  void shouldRefuseTooManyGraphemeClustersUnderTheCodePointCap() {
    assertThat(UserText.check(FAMILY.repeat(51), 50, SINGLE)).isEqualTo(TOO_LONG);
  }

  @Test
  void shouldRefuseMoreCodePointsThanTenTimesTheLimit() {
    assertThat(UserText.check("a" + "\u0301".repeat(499), 50, SINGLE)).isNull();
    assertThat(UserText.check("a" + "\u0301".repeat(500), 50, SINGLE)).isEqualTo(TOO_LONG);
  }
}
