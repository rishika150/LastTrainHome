package com.lasttrainhome.transit;

import java.util.Optional;

/** A line as passengers know it. The color is six hexadecimal digits, if the feed gives one. */
public record Route(String id, String name, Optional<String> color) {
}
