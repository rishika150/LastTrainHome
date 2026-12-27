package com.lasttrainhome.planning;

import com.lasttrainhome.routing.Router;
import java.time.LocalDate;

/**
 * Supplies a router for a travel date and buffer that can be used for windows until a time, which counts
 * from midnight on that date. It may return the same one to several planners.
 */
@FunctionalInterface
public interface RouterSource {

    Router routerFor(LocalDate travelDate, int bufferSeconds, int until);
}
