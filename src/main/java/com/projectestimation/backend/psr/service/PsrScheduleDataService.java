package com.projectestimation.backend.psr.service;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.projectestimation.backend.projectschedule.model.ProjectSchedule;
import com.projectestimation.backend.projectschedule.model.ProjectScheduleTask;
import com.projectestimation.backend.projectschedule.model.ProjectScheduleTaskBreakdown;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleRepository;
import com.projectestimation.backend.projectschedule.repository.ProjectScheduleTaskBreakdownRepository;
import com.projectestimation.backend.psr.dto.PsrActivityDto;
import com.projectestimation.backend.psr.dto.PsrContentDto;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PsrScheduleDataService {

    private final ProjectScheduleRepository projectScheduleRepository;

    private final ProjectScheduleTaskBreakdownRepository
            projectScheduleTaskBreakdownRepository;

    private final PsrPeriodCalculator psrPeriodCalculator;

    @Transactional(readOnly = true)
    public PsrContentDto buildPsrContent(
            Long opportunityId,
            PsrPeriod period
    ) {

        ProjectSchedule schedule =
                projectScheduleRepository
                        .findByOpportunityIdWithTasks(opportunityId)
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "Project schedule not found for opportunity: "
                                                + opportunityId
                                )
                        );

        List<PsrActivityDto> activitiesPerformed =
                new ArrayList<>();

        List<PsrActivityDto> nextWeekPlannedActivities =
                new ArrayList<>();

        List<PsrPeriod> periods =
                psrPeriodCalculator.calculatePeriods(
                        schedule.getProjectStartDate(),
                        schedule.getProjectEndDate()
                );

        PsrPeriod nextPeriod = null;

        for (PsrPeriod candidate : periods) {
            if (candidate.version() == period.version() + 1) {
                nextPeriod = candidate;
                break;
            }
        }

        List<ProjectScheduleTaskBreakdown> breakdowns =
                projectScheduleTaskBreakdownRepository
                        .findByOpportunityIdOrdered(opportunityId);

        projectScheduleTaskBreakdownRepository.flush();

        for (ProjectScheduleTaskBreakdown breakdown : breakdowns) {

            ProjectScheduleTask task =
                    breakdown.getProjectScheduleTask();

            if (task == null) {
                continue;
            }

            Integer actualProgress = breakdown.getProgress();

            String status;

            if ("Not Started".equalsIgnoreCase(breakdown.getStatus())
                    || actualProgress == null
                    || actualProgress == 0) {

                status = "Pending";
                actualProgress = 0;

            } else if ("Completed".equalsIgnoreCase(breakdown.getStatus())
                    || "Complete".equalsIgnoreCase(breakdown.getStatus())
                    || "Done".equalsIgnoreCase(breakdown.getStatus())
                    || actualProgress >= 100) {

                status = "Completed";
                actualProgress = 100;

            } else {
                status = "In Progress";
            }

            if (isActivityInPeriod(breakdown, period)) {
                PsrActivityDto activity =
                        buildPeriodActivity(breakdown, period, status);

                if (activity != null) {
                    activitiesPerformed.add(activity);
                }
            }

            if (nextPeriod != null
                    && isActivityInPeriod(breakdown, nextPeriod)) {

                PsrActivityDto activity =
                        buildPeriodActivity(breakdown, nextPeriod, status);

                if (activity != null) {
                    nextWeekPlannedActivities.add(activity);
                }
            }
        }

        return new PsrContentDto(
                activitiesPerformed,
                nextWeekPlannedActivities,
                getRiskStatus(),
                "",
                "",
                period.startDate().toString(),
                period.endDate().toString(),
                LocalDate.now().toString()
        );
    }

    /**
     * Builds the activity data for only the part of the activity
     * that falls inside the supplied PSR period.
     *
     * Duration and progress are allocated proportionally using
     * working days. Cumulative rounding ensures that the allocated
     * duration across all periods equals the original planned duration.
     */
    
private PsrActivityDto buildPeriodActivity(
        ProjectScheduleTaskBreakdown breakdown,
        PsrPeriod period,
        String currentStatus
) {

    if (breakdown == null || period == null) {
        return null;
    }

    ProjectScheduleTask task = breakdown.getProjectScheduleTask();

    if (task == null) {
        return null;
    }

    LocalDate activityStart = breakdown.getPlannedStartDate();
    LocalDate activityEnd = breakdown.getPlannedEndDate();

    if (activityStart == null && activityEnd == null) {
        activityStart = breakdown.getActualStartDate();
        activityEnd = breakdown.getActualEndDate();
    }

    if (activityStart == null && activityEnd == null) {
        return null;
    }

    if (activityStart == null) {
        activityStart = activityEnd;
    }

    if (activityEnd == null) {
        activityEnd = activityStart;
    }

    if (activityStart.isAfter(activityEnd)) {
        return null;
    }

    LocalDate periodActivityStart =
            activityStart.isAfter(period.startDate())
                    ? activityStart
                    : period.startDate();

    LocalDate periodActivityEnd =
            activityEnd.isBefore(period.endDate())
                    ? activityEnd
                    : period.endDate();

    if (periodActivityStart.isAfter(periodActivityEnd)) {
        return null;
    }

    int totalActivityWorkingDays =
            countWorkingDays(activityStart, activityEnd);

    if (totalActivityWorkingDays <= 0) {
        return null;
    }

    Integer configuredDuration = breakdown.getDuration();

    int totalDuration =
            configuredDuration != null && configuredDuration > 0
                    ? configuredDuration
                    : totalActivityWorkingDays;

    // Working days completed before this reporting period.
    LocalDate dayBeforePeriod = period.startDate().minusDays(1);

    LocalDate endBeforePeriod =
            dayBeforePeriod.isBefore(activityEnd)
                    ? dayBeforePeriod
                    : activityEnd;

    int workingDaysBeforePeriod =
            endBeforePeriod.isBefore(activityStart)
                    ? 0
                    : countWorkingDays(activityStart, endBeforePeriod);

    // Working days elapsed from activity start through this period.
    int workingDaysThroughPeriod =
            countWorkingDays(activityStart, periodActivityEnd);

    int durationAllocatedBeforePeriod =
            (int) Math.round(
                    (double) totalDuration
                            * workingDaysBeforePeriod
                            / totalActivityWorkingDays
            );

    int durationAllocatedThroughPeriod =
            (int) Math.round(
                    (double) totalDuration
                            * workingDaysThroughPeriod
                            / totalActivityWorkingDays
            );

    int periodDuration =
            durationAllocatedThroughPeriod
                    - durationAllocatedBeforePeriod;

    if (periodDuration <= 0) {
        return null;
    }

    LocalDate actualFinishDate = breakdown.getActualEndDate();

    /*
     * Determine completion as of the end of THIS PSR period.
     * A completion recorded in a future period must not make
     * an earlier PSR appear completed.
     */
    boolean completedByPeriodEnd =
            actualFinishDate != null
                    && !actualFinishDate.isAfter(period.endDate());

    String periodStatus;
    int periodProgress;

    if (completedByPeriodEnd) {

        periodStatus = "Completed";
        periodProgress = 100;

    } else if (actualFinishDate != null
            && actualFinishDate.isAfter(period.endDate())) {

        periodStatus = "In Progress";

        periodProgress =
                (int) Math.round(
                        (double) durationAllocatedThroughPeriod
                                * 100
                                / totalDuration
                );

    } else {

        periodStatus = currentStatus;

        periodProgress =
                (int) Math.round(
                        (double) periodDuration
                                * 100
                                / totalDuration
                );
    }

    periodProgress = Math.min(periodProgress, 100);

    /*
     * Do not expose a future actual finish date in an earlier PSR.
     */
    String actualFinishForPeriod =
            completedByPeriodEnd
                    ? toString(actualFinishDate)
                    : null;

    return new PsrActivityDto(
            breakdown.getId(),
            task.getSequence(),
            task.getTaskName(),
            breakdown.getActivityName(),
            periodStatus,
            periodProgress,
            periodDuration,
            toString(periodActivityStart),
            toString(periodActivityEnd),
            actualFinishForPeriod
    );
}


    /**
     * Counts working days inclusively, excluding Saturday and Sunday.
     */
    private int countWorkingDays(
            LocalDate startDate,
            LocalDate endDate
    ) {

        if (startDate == null
                || endDate == null
                || startDate.isAfter(endDate)) {
            return 0;
        }

        int workingDays = 0;

        LocalDate date = startDate;

        while (!date.isAfter(endDate)) {

            DayOfWeek dayOfWeek = date.getDayOfWeek();

            if (dayOfWeek != DayOfWeek.SATURDAY
                    && dayOfWeek != DayOfWeek.SUNDAY) {
                workingDays++;
            }

            date = date.plusDays(1);
        }

        return workingDays;
    }

    /**
     * Checks whether an activity overlaps a PSR period.
     *
     * Planned dates are preferred. Actual dates are used only when
     * planned dates are unavailable.
     */
    private boolean isActivityInPeriod(
            ProjectScheduleTaskBreakdown breakdown,
            PsrPeriod period
    ) {

        if (breakdown == null || period == null) {
            return false;
        }

        LocalDate plannedStart =
                breakdown.getPlannedStartDate();

        LocalDate plannedEnd =
                breakdown.getPlannedEndDate();

        LocalDate actualStart =
                breakdown.getActualStartDate();

        LocalDate actualEnd =
                breakdown.getActualEndDate();

        if (plannedStart != null || plannedEnd != null) {
            return datesOverlap(
                    plannedStart,
                    plannedEnd,
                    period.startDate(),
                    period.endDate()
            );
        }

        if (actualStart != null || actualEnd != null) {
            return datesOverlap(
                    actualStart,
                    actualEnd,
                    period.startDate(),
                    period.endDate()
            );
        }

        return false;
    }

    private boolean datesOverlap(
            LocalDate activityStart,
            LocalDate activityEnd,
            LocalDate periodStart,
            LocalDate periodEnd
    ) {

        LocalDate start =
                activityStart != null
                        ? activityStart
                        : activityEnd;

        LocalDate end =
                activityEnd != null
                        ? activityEnd
                        : activityStart;

        if (start == null || end == null) {
            return false;
        }

        return !end.isBefore(periodStart)
                && !start.isAfter(periodEnd);
    }

    private String getRiskStatus() {
        return null;
    }

    private String toString(LocalDate date) {
        return date != null ? date.toString() : null;
    }

    public ProjectSchedule getScheduleForPsr(Long opportunityId) {

        return projectScheduleRepository
                .findByOpportunityIdWithTasks(opportunityId)
                .orElseThrow(() ->
                        new IllegalStateException(
                                "Project schedule not found for opportunity: "
                                        + opportunityId
                        )
                );
    }
}