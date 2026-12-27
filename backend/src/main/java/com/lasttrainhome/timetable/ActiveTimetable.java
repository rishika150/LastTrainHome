package com.lasttrainhome.timetable;

import com.lasttrainhome.planning.MeetingPlanner;
import com.lasttrainhome.transit.TimetableSnapshot;

/** An imported timetable together with the planner that uses it, so that both are replaced in one step. */
public record ActiveTimetable(TimetableSnapshot snapshot, MeetingPlanner planner, RouterCache cache) {
}
