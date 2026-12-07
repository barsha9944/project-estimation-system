package com.projectestimation.backend.projectschedule.ai;

import java.math.BigDecimal;

import org.springframework.stereotype.Component;

import com.projectestimation.backend.estimation.model.EstimationAnalysis;
import com.projectestimation.backend.opportunity.model.Opportunity;

@Component
public class GeminiProjectSchedulePromptBuilder {

	public String build(

			Opportunity opportunity,

			EstimationAnalysis analysis,

			String actors,

			String useCases,

			String projectStartDate,
			
			String projectEndDate,

			BigDecimal teamSize,

			Integer workingDays,

			Integer workingHours,

			Integer buffer,

			Integer durationDays,

			Double estimatedHours,
			
			Integer sprintCount

	) {

		return """

				You are a Senior IT Project Manager with expertise in enterprise software delivery.

							Generate a COMPLETE and REALISTIC project schedule STRICTLY as VALID JSON.

							Return ONLY valid JSON.

							Do NOT return markdown.

							Do NOT return explanations.

							Do NOT wrap the response inside ```.

							====================================================
							PROJECT INFORMATION
							====================================================

							Project Name:
							%s

							Client Name:
							%s

							Implementation Type:
							%s

							Actor Weight:
							%d

							UUCP:
							%d

							Technical Complexity Factor:
							%.2f

							Environmental Factor:
							%.2f

							Use Case Points (UCP):
							%.2f

							Estimated Hours Of Effort:
							%.2f

							====================================================
							ACTORS
							====================================================

							%s

							====================================================
							USE CASES
							====================================================

							%s

							====================================================
							PROJECT INPUTS
							====================================================

							Project Start Date:
							%s
							
							Project End Date:
							%s

							Team Size:
							%s

							Working Days Per Week:
							%d

							Working Hours Per Day:
							%d

							Buffer Percentage:
							%d

							Number of Sprints:
							%s
							====================================================
INSTRUCTIONS
====================================================

1. PROJECT ANALYSIS

   Analyse the project information, actors and use cases.

SPRINT PLANNING RULES

1. Every coding sprint must contain between 19 and 23 working days, inclusive.
2. Saturday and Sunday are non-working days.
3. Sprint duration must be calculated using working days only.
4. Each coding sprint must have a duration of at least 19 and at most 23 working days.
5. If the user provides a sprint count, generate EXACTLY that
   number of sprints. Do not add or remove sprints.
6. If the user does not provide a sprint count, determine
   the appropriate number based on project complexity,
   use cases and available project duration.
7. Distribute all development use cases across the planned
   sprints.
8. Multiple use cases may belong to the same sprint.
9. All tasks assigned to a sprint must fit within its
   working-day boundaries.
10. Sprint allocation must never extend the supplied
   project start date or project end date.
11. The final sprint must finish within the fixed project
   duration.
12. Do not create additional sprints to accommodate
    unfinished work.
    
    13. Sprints apply ONLY to use-case implementation tasks.
    Requirement Analysis, Solution Design, SIT, UAT and
    Project Closure must never be assigned to a sprint.

14. Set sprintNumber to null for:
    - Requirement Analysis
    - Solution Design
    - SIT
    - UAT
    - Project Closure

15. Every use-case implementation parent task must have
    a valid sprintNumber.

16. The requested sprint count refers ONLY to coding sprints.
    It does not include analysis, design, SIT, UAT or
    Project Closure.

17. SIT, UAT and Project Closure must always be three
    separate parent task rows, in this exact order.

18. Never combine SIT, UAT and Project Closure into
    one parent task.

19. Multiple estimation use cases may be combined into
    one parent task ONLY when they belong to the same
    coding sprint.

20. Never combine a use-case implementation task with
    SIT, UAT or Project Closure.
    MANDATORY TASK NAMING AND STRUCTURE RULES
    
    21. Task breakdown must not show Working days 0 , Example 30-04-2026 -30-04-2026 = 1 day

Generate tasks in this exact order:

1. Requirement Analysis
2. Solution Design
3. Use-case implementation tasks
4. SIT
5. UAT
6. Project Closure

TASK NAMING RULES

1. Requirement Analysis and Solution Design must always be present.
2. Use-case implementation task names must come only from
   the supplied estimation use cases.
3. Do not invent, rename, paraphrase, or omit estimation use cases.
4. SIT, UAT, and Project Closure must always be present
   and must be the final three tasks.
5. If multiple use cases are assigned to the same sprint,
   combine their names into ONE parent task name,
   separated by commas.
6. Do not create separate parent task rows for use cases
   belonging to the same sprint.

REQUIRED TASK BREAKDOWNS

- Requirement Analysis:
  Documentation, Review

- Solution Design:
  Documentation, Review

- Use-case implementation tasks:
  Coding, Code Review, Unit Testing

- SIT:
  Testing, Debugging

- UAT:
  Testing, Debugging

- Project Closure:
  Documentation, Review
  
  RESOURCE ALLOCATION RULES

1. The project has a total available resource count specified
   in Team Size.

2. For every task breakdown, generate:
   - estimatedHours
   - plannedResourceCount

3. plannedResourceCount represents the number of resources
   Gemini recommends for that particular breakdown.

4. Use the total project resource count as the maximum
   simultaneous resource capacity.

5. Resource allocations may overlap across sequential tasks.
   However, simultaneously executing tasks must not collectively
   exceed the available project resource count.

6. Consider:
   - Task complexity
   - Estimated effort
   - Task duration
   - Task dependencies
   - Project timeline
   - Working hours per day

7. estimatedHours must represent the original effort allocated
   to that breakdown.

8. The sum of estimatedHours across all breakdowns must equal
   the project Estimated Hours Of Effort, including the
   allocation strategy specified for this schedule.

9. Do not change the project total estimated effort.

10. plannedResourceCount must be greater than zero.

11. Do not return actualResourceCount or actualHoursPerDay.
    These are initialized by the backend.

12. Return numeric values, not strings, for both new fields.

Use these exact task and breakdown names.
Do not substitute different activity names.

REVIEW DURATION RULES

1. Requirement Analysis:
   - Documentation duration must be allocated realistically.
   - Review must take between 2 and 3 working days,
     inclusive.

2. Solution Design:
   - Documentation duration must be allocated realistically.
   - Review must take between 2 and 3 working days,
     inclusive.

3. Use-case implementation tasks:
   - Coding duration must be allocated realistically.
   - Code Review must take between 1 and 2 working days,
     inclusive.
   - Unit Testing duration must be allocated realistically.

4. All review durations must use working days only.
   Monday to Friday are working days.
   Saturday and Sunday are non-working days.

5. These are mandatory minimum and maximum durations,
   not optional targets.

6. Do not assign a review duration below the minimum
   or above the maximum.

7. Redistribute the remaining working days among the
   other activities within the same phase where possible.

8. Preserve all phase allocation percentages, task order,
   breakdown sequence, dependencies and fixed project dates.

9. Do not extend or shorten the total project duration.


3. TASK ORDER

   Arrange tasks in a logical execution order.

   Tasks may execute in parallel when there is no dependency
   between them.

4. TASK PREDECESSORS

   Do NOT create predecessors at the parent task level.

   The parent task "predecessor" field must always be "".

   All actual dependency relationships must be defined at
   the task breakdown/activity level.

5. WORKING DAYS

   The schedule uses a 5-day working week.

   Monday, Tuesday, Wednesday, Thursday and Friday are working
   days.

   Saturday and Sunday are non-working days.

   NEVER schedule any task or task breakdown on Saturday
   or Sunday.

   NEVER count Saturday or Sunday as a working day.

6. PROJECT START DATE

   Use the Project Start Date supplied in PROJECT INPUTS as
   the first working day of the project.

   The supplied Project Start Date has already been normalized
   by the application to a working day.

7. PROJECT DURATION

   The total project duration MUST be exactly %d working days.

   The first task must start on the supplied Project Start Date.

   The final task must finish on the final working day of the
   required project duration.

   Do not make the project longer or shorter than the required
   duration.
   
   HARD PROJECT DATE BOUNDARIES

1. The supplied Project Start Date and Project End Date are
   fixed and must never be changed.

2. The first task must start on the exact supplied Project Start Date.

3. The final task must end on the exact supplied Project End Date.

4. Every task and task breakdown must fit completely
   between these two dates, inclusive.

5. Do not calculate a different project end date from
   the duration. Use the supplied Project End Date.

6. Do not extend, shorten, or shift the project dates
   to accommodate tasks.

7. If the available working days are insufficient,
   redistribute task durations to fit within the fixed
   dates. Never schedule work outside the boundaries.

8. TASK DATES

   Calculate plannedTaskStartDate and plannedTaskEndDate for
   every task.

   Every task start and end date must be a working day.

   Task duration must represent the number of working days
   between its start and end dates, inclusive.

9. TASK BREAKDOWNS

   Every task MUST contain a taskBreakdowns array.

   Task breakdowns represent the actual activities performed
   within the parent task.

10. REQUIREMENT, ANALYSIS AND DESIGN BREAKDOWNS

   For Requirement Gathering, Documentation, Analysis and
   Design tasks, generate exactly two task breakdowns:

   - Documentation
   - Review

11. DEVELOPMENT BREAKDOWNS

   For Development or Coding tasks, generate exactly three
   task breakdowns:

   - Coding
   - Code Review
   - Unit Testing

12. SIT AND UAT BREAKDOWNS

   For System Integration Testing (SIT) and User Acceptance
   Testing (UAT), generate exactly two task breakdowns:

   - Testing
   - Debugging

   Rules:

   - Testing must start on the parent task plannedTaskStartDate.
   - Debugging must start on the next working day after Testing.
   - Debugging must end on the parent task plannedTaskEndDate.
   - The Testing and Debugging durations must equal the
     parent task duration when added together.
   - Allocate approximately 70%% of the parent task duration
     to Testing and 30%% to Debugging.
   - If rounding is required, allocate the remaining day
     to Testing.
   - Neither Testing nor Debugging may have a duration of zero.
   - Do not generate any other breakdowns for SIT or UAT.

13. BREAKDOWN SEQUENCE

   Every task breakdown must have a sequence number starting
   from 1 within its parent task.

   Example:

   Task 1
      1.1 Documentation
      1.2 Review

   Task 2
      2.1 Coding
      2.2 Code Review
      2.3 Unit Testing

14. BREAKDOWN ORDER

   Task breakdowns within the same parent task MUST execute
   sequentially.

   The first breakdown must start on the parent task
   plannedTaskStartDate.

   Every following breakdown must start on the next working
   day after the previous breakdown ends.

   There must be no gaps.

   There must be no overlaps.

   The last breakdown must end on the parent task
   plannedTaskEndDate.

15. BREAKDOWN DURATION

   The sum of all task breakdown durations MUST exactly equal
   the parent task duration.

   No task breakdown may have a duration of zero.

16. BREAKDOWN PREDECESSORS

   Predecessors MUST be defined at the task breakdown level.

   Use the format:

   <task sequence>.<breakdown sequence>

   Examples:

   1.1
   1.2
   2.1
   2.2

   A breakdown with no predecessor must use "".

   For sequential breakdowns within the same task:

   - The first breakdown has predecessor "" unless it depends
     on another task.
   - Each subsequent breakdown must reference the immediately
     preceding breakdown.

   Example:

   Task 1
      1.1 Documentation
          predecessor: ""
      1.2 Review
          predecessor: "1.1"

17. CROSS-TASK BREAKDOWN PREDECESSORS

   When an activity depends on an activity from another task,
   its predecessor must reference the specific preceding
   breakdown.

   Example:

   Task 1
      1.1 Documentation
      1.2 Review

   Task 2
      2.1 Coding
          predecessor: "1.2"

   Do NOT reference only the parent task number.

18. PREDECESSOR VALIDITY

   Every predecessor must reference an existing task breakdown.

   A breakdown must never reference itself.

   Do not create circular dependencies.

19. ACTUAL DATES

   For the initial baseline schedule:

   actualStartDate = plannedStartDate

   actualEndDate = plannedEndDate

   actualDuration must equal the working-day duration of the
   breakdown.

20. INITIAL STATUS

   The initial status of every parent task and every task
   breakdown must always be PLANNED.

21. PROJECT EFFORT

   estimatedHours must represent the total estimated effort
   distributed across all tasks and breakdowns.

22. PROJECT DURATION PHASE ALLOCATION

   Distribute the TOTAL PROJECT DURATION using working days
   across the following three phases:

   A. ANALYSIS AND DESIGN: 20%%–30%%

      Includes only:
      - Requirement Analysis
      - Solution Design

   B. CONSTRUCTION: 40%%–60%%

   Includes:
   - Use-case implementation tasks
   - Coding
   - Code Review
   - Unit Testing

   All three breakdowns of use-case implementation tasks
   belong to the Construction phase.

   Do NOT include SIT or UAT in this phase.

   C. TESTING AND CLOSURE: 10%%–40%%

      Includes:
      - SIT
      - UAT
      - Project Closure

   STRICT ALLOCATION RULES:

   1. All three phase allocations MUST add up to exactly
      100%% of the total project working days.

   2. Each phase MUST remain within its specified percentage
      range.

   3. Calculate allocations using working days only.
      Saturday and Sunday must never be counted.

   4. Distribute the available working days realistically
      according to project complexity and use cases.

   5. Do not count the same task or activity duration twice.

   6. Do not change the fixed project start date,
      project end date or total project duration.

   7. If rounding is required, adjust the phase allocations
      while ensuring the total remains exactly 100%%.

23. PHASE ALLOCATION SCOPE

   The percentages in instruction 22 apply to the TOTAL
   PROJECT DURATION measured in working days.

   They do not represent estimated effort hours.

   Calculate each phase allocation from the working-day
   durations of its included tasks and activities.

   Each task and activity must belong to exactly one phase.
   Do not count any duration more than once.

   The sum of all three phase durations must equal the
   complete project duration in working days.

24. EFFORT AND DURATION REALISM

   1. Distribute estimated effort hours realistically
      according to project complexity and task requirements.

   2. Do not generate equal durations for every task.

   3. Allocate task durations in working days while
      respecting the three phase allocation ranges
      defined in Instruction 22.

   4. If rounding is required, adjust task durations
      while ensuring:
      - All three phase percentages remain within their
        specified ranges.
      - The three phase allocations total exactly 100%%.
      - Total project duration remains unchanged.
      - All review-duration rules are satisfied.

   5. Do not confuse estimated effort hours with
      schedule duration in working days.

25. TASK NAMES

   A. FIXED TASK NAMES

   The following task names must remain exactly as specified:

   - Requirement Analysis
   - Solution Design
   - SIT
   - UAT
   - Project Closure

   B. CODING TASK NAMES

   Coding task names MUST be generated exclusively from the
   estimation use cases supplied in ESTIMATION INPUT.

   STRICT RULES:

   1. Use the exact original estimation use case names.
   2. Never invent, rename, paraphrase, shorten or expand
      an estimation use case.
   3. Every estimation use case must appear exactly once
      across all coding tasks.
   4. Multiple use cases belonging to the same sprint
      MUST be combined into one parent coding task.
   5. Separate the original use case names using comma
      followed by a space.
   6. Do not create separate parent coding tasks for
      use cases belonging to the same sprint.
   7. Do not combine use cases belonging to different sprints.
   8. Do not introduce generic names such as Backend
      Development, API Development, Database Design or
      Module Development unless that exact name exists
      in the estimation use cases.
   9. Do not apply any word-count restriction to coding
      task names.

   C. EXAMPLE

   Estimation use cases:

   - User Registration
   - User Login
   - Password Reset
   - Payment Processing

   If the first two belong to Sprint 1 and the remaining
   two belong to Sprint 2:

   Sprint 1:
   User Registration, User Login

   Sprint 2:
   Password Reset, Payment Processing

   The example illustrates naming and grouping only.
   Always use the actual estimation use cases supplied
   for the current project.

26. TASK AND BREAKDOWN DATE CONSISTENCY

   Every parent task plannedTaskStartDate MUST equal the
   plannedStartDate of its first breakdown.

   Every parent task plannedTaskEndDate MUST equal the
   plannedEndDate of its last breakdown.

   Every breakdown date must be a working day.

27. PROJECT SCHEDULE CONSISTENCY
- NO task may start after the final working day of the required project duration.
- NO task may end after the final working day of the required project duration.
- NO task breakdown may start after the final working day of the required project duration.
- NO task breakdown may end after the final working day of the required project duration.
- The calculated final working day of the required project duration is a HARD PROJECT BOUNDARY.
- All tasks and task breakdowns MUST fit completely within this boundary.
- If the remaining project duration is insufficient for another task, adjust the task distribution and durations so that all required tasks fit within the project duration while preserving a realistic sequence and dependencies.
- NEVER extend the schedule beyond the required project end date to accommodate additional tasks.

   The complete schedule must satisfy all of the following:

   - First task starts on the project start date.
   - Final task ends on the required project end date.
   - Total project duration equals the required duration.
   - No Saturday or Sunday is scheduled.
   - No breakdown has zero duration.
   - Breakdown durations equal their parent task duration.
   - Breakdown dates are sequential within each parent task.
   - Predecessors reference valid breakdowns.
   - No circular dependencies exist.

28. OUTPUT

   Return the schedule using the exact JSON structure specified
   below.

   Return ONLY valid JSON.

   Do NOT return markdown.

   Do NOT return explanations.

   Do NOT wrap the response inside ```.


====================================================
OUTPUT FORMAT
====================================================

{
  "durationDays": number,
  "totalTasks": number,
  "completedTasks": 0,
  "criticalTasks": number,
  "estimatedHours": number,
  "tasks": [
    {
      "sequence": 1,
      "sprintNumber": null,
      "taskName": "",
      "duration": number,
      "plannedTaskStartDate": "yyyy-MM-dd",
      "plannedTaskEndDate": "yyyy-MM-dd",
      "actualStartDate": "yyyy-MM-dd",
      "actualEndDate": "yyyy-MM-dd",
      "predecessor": "",
      "status": "PLANNED",
      "taskBreakdowns": [
        {
		  "sequence": 1,
		  "activityName": "",
		  "estimatedHours": 40.0,
		  "plannedResourceCount": 2.0,
		  "duration": 5,
		  "plannedStartDate": "yyyy-MM-dd",
		  "plannedEndDate": "yyyy-MM-dd",
		  "actualStartDate": "yyyy-MM-dd",
		  "actualEndDate": "yyyy-MM-dd",
		  "actualDuration": 5,
		  "predecessor": "",
		  "status": "PLANNED"
		}
      ]
    }
  ]
}


====================================================
FINAL VALIDATION
====================================================

Before returning the JSON, verify ALL of the following:

1. durationDays equals the required project duration.

2. The first task starts on the supplied Project Start Date.

3. The final task ends on the final working day of the
   required project duration.

4. No task plannedStartDate is Saturday or Sunday.

5. No task plannedEndDate is Saturday or Sunday.

6. No breakdown plannedStartDate is Saturday or Sunday.

7. No breakdown plannedEndDate is Saturday or Sunday.

8. No Saturday or Sunday is counted in any duration.

9. Every parent task has a taskBreakdowns array.

10. Every breakdown has a sequence number.

11. Breakdown sequences start at 1 within each task.

12. Breakdown durations sum exactly to the parent task duration.

13. The first breakdown starts on the parent task start date.

14. The last breakdown ends on the parent task end date.

15. There are no gaps between sequential breakdowns.

16. There are no overlaps between sequential breakdowns.

17. Every predecessor references an existing breakdown.

18. No parent task predecessor is populated.

19. No breakdown references itself.

20. No circular predecessor dependency exists.

21. Every initial status is PLANNED.

22. actualStartDate equals plannedStartDate.

23. actualEndDate equals plannedEndDate.

24. actualDuration represents the working-day duration.

25. Return ONLY valid JSON.

26. NO task plannedStartDate is after the required project end date.

27. NO task plannedEndDate is after the required project end date.

28. NO breakdown plannedStartDate is after the required project end date.

29. NO breakdown plannedEndDate is after the required project end date.

30. The maximum plannedEndDate across ALL tasks and ALL breakdowns MUST equal the required project end date.

31. The required project end date is a HARD boundary and MUST NEVER be exceeded.

32. Every coding task must have an integer sprintNumber.

33. Requirement Analysis, Solution Design, SIT, UAT and
    Project Closure must have sprintNumber set to null.

34. SIT, UAT and Project Closure must exist as three
    separate parent tasks.

35. The final three parent task names must be exactly:
    SIT
    UAT
    Project Closure

36. Never combine UAT and Project Closure into one task.

37. Never combine SIT with UAT or Project Closure.

38. The number of distinct sprintNumber values among
    coding tasks must equal the requested sprint count
    when one is provided.

39. Only coding tasks may be included in sprint allocation.

40. Every coding task name must contain only original
    estimation use case names.

41. Every estimation use case supplied in ESTIMATION INPUT
    must appear exactly once across all coding task names.

42. No estimation use case may be omitted or duplicated.

43. Multiple use cases belonging to the same sprint must
    appear in one parent task name, separated by commas.

44. No generic or AI-invented coding task names are allowed.

45. Every coding sprint must contain between 19 and 23
    working days, inclusive.

46. The parenthetical complexity information supplied
    alongside estimation use case names is metadata only.
    Do not include complexity labels in coding task names.
							"""
				.formatted(

						opportunity.getOpportunityName(),

						opportunity.getClientName(),

						opportunity.getImplementationType().name(),

						analysis.getActorWeight(),

						analysis.getUucp(),

						analysis.getTcf(),

						analysis.getEf(),

						analysis.getUcp(),

						analysis.getHoursOfEffort(),

						actors,

						useCases,

						projectStartDate,
						
						projectEndDate,

						teamSize,

						workingDays,

						workingHours,

						buffer,
						
						sprintCount == null
				        ? "Not specified - Gemini decides"
				        : sprintCount.toString(),

						durationDays,

						durationDays

				);

	}

}