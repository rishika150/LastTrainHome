package com.lasttrainhome.groups;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * @param lifetime how long after its creation a group is deleted
 * @param cleanupInterval how often expired groups are looked for
 * @param simultaneousPlans how many plans may be calculated at once, because each needs memory for its graph
 */
@ConfigurationProperties("groups")
public record GroupProperties(Duration lifetime, Duration cleanupInterval, int simultaneousPlans) {
}
