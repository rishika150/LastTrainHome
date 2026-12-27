package com.lasttrainhome.groups;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Deletes expired groups with everything about their members. Requests already refuse them before that. */
@Component
class ExpiredGroupCleanup {

    private static final Logger LOG = LoggerFactory.getLogger(ExpiredGroupCleanup.class);

    private final GroupService groups;

    ExpiredGroupCleanup(GroupService groups) {
        this.groups = groups;
    }

    /** If one run fails, the next one deletes the same groups. */
    @Scheduled(fixedDelayString = "${groups.cleanup-interval}")
    void run() {
        int deleted = groups.deleteExpired();
        if (deleted > 0) {
            LOG.atInfo().addKeyValue("groups", deleted).log("Deleted expired groups");
        }
    }
}
