package games.strategy.engine.data.serializer;

import com.google.gson.JsonElement;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import java.math.BigDecimal;
import lombok.experimental.UtilityClass;

/**
 * Reads single JSON values. Refuses what Gson quietly turns into another value, eg: the number
 * 4294967303 into 7, or the text "yes" into false.
 */
@UtilityClass
public class JsonValues {

  public static String toText(final JsonElement json) {
    if (!(json instanceof JsonPrimitive text) || !text.isString()) {
      throw new JsonParseException("Not a text: " + json);
    }
    return text.getAsString();
  }

  public static boolean toFlag(final JsonElement json) {
    if (!(json instanceof JsonPrimitive flag) || !flag.isBoolean()) {
      throw new JsonParseException("Neither true nor false: " + json);
    }
    return flag.getAsBoolean();
  }

  /**
   * Returns a whole number.
   *
   * @throws ArithmeticException if the number has a fraction, or is too large.
   */
  public static int toInt(final JsonElement json) {
    if (!(json instanceof JsonPrimitive number) || !number.isNumber()) {
      throw new JsonParseException("Not a number: " + json);
    }
    return number.getAsBigDecimal().intValueExact();
  }

  /**
   * Returns a decimal that is stored as text.
   *
   * @throws NumberFormatException if it is no decimal, or if its digits or its exponent are beyond
   *     Gson's limits. Adding 1 to 1e100000000 takes half a minute.
   */
  public static BigDecimal toDecimal(final JsonElement json) {
    toText(json);
    return json.getAsBigDecimal();
  }
}
