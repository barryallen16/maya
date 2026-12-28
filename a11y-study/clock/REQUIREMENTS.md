# Clock accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `com.google.android.deskclock`, the stock DeskClock build on OxygenOS.
The study created one test alarm and deleted it again.
It started and reset one existing preset timer and the stopwatch.
All preset timers and alarms were verified unchanged afterwards.

## Navigation

Five bottom tabs sit in `navigation_bar`: Alarms, World clock, Timers, Stopwatch, Bedtime.
Tab containers are `tab_menu_alarm`, `tab_menu_clock`, `tab_menu_timer`, `tab_menu_stopwatch`, and `tab_menu_bedtime`.
The selected tab carries the selected flag and an active indicator pill.
Its label uses `navigation_bar_item_large_label_view`.
Other tabs use `navigation_bar_item_small_label_view`.
The toolbar title `action_bar_title` changes per tab.
Every tab has the same `overflow_action_button` "More options" at the top right.
Tabs behave like swipeable pager pages.
Dumps occasionally returned a neighbouring tab's hierarchy while another tab was visible.
Check the toolbar title and the selected tab when a dump looks wrong.

## Alarms tab

Alarms are grouped under section headers `alarm_group_title`.
The test device showed groups named for wake-up alarms and other alarms.
Each alarm is an `alarm_card` CardView.
Its description reads "Alarm <days or label> <time> Alarm is currently enabled." or "...disabled."
Inside a card, `days_of_week` shows the repeat pattern in short day letters.
`upcoming_instance_label` shows the next occurrence, such as "Today", or "Not scheduled" when disabled.
A user-set `label` TextView shows when the alarm has one.
`digital_clock` shows the time and is clickable.
The card switch is `onoff`, described "<time> alarm".
A `fab` Button "Add alarm" sits at the bottom right.
Actual alarm times and labels from the test device are absent from these notes.

## Add alarm flow

Tapping the FAB opens a Material time picker dialog.
The header `header_title` reads "Select time".
Hour and minute fields are `material_hour_tv` and `material_minute_tv`.
Radial hour numbers are clickable TextViews around the dial.
The chosen number carries the selected flag.
`material_timepicker_mode_button` is described "Switch to text input mode for the time input."
Dialog buttons are `material_timepicker_cancel_button` "Cancel" and `material_timepicker_ok_button` "OK".
Back or Cancel dismisses the picker with nothing saved.
Tapping OK creates the alarm immediately.
There is no label or repeat step after OK in this build.
The new alarm starts enabled for its next occurrence, which defaults to the next hour.
Its card gains a `preemptive_dismiss` Button "Dismiss" for that next occurrence.
The study test alarm was deleted again through the edit panel below.

## Alarm edit panel

Tapping a card body, outside the clock and switch, expands an inline edit panel over the list.
A `touch_outside` area dismisses it.
`clock_container` holds the time with a `clock_edit_button` "Edit" that reopens the time picker.
`scroll_left_button` and `scroll_right_button` sit under the clock.
Repeat days are CheckBoxes `day_button_0` to `day_button_6`, labelled S, M, T, W, T, F, S.
A `schedule_alarm_action` "Schedule alarm" row sits under the days.
`label_setting` and `ringtone_setting` are full-width clickable groups.
Vibrate is a full-row Switch with id `vibrate`.
An `assistant_routine_container` holds an `assistant_routine_button`.
`delete_button` "Delete" sits at the bottom left.
`save_button` "Save" sits at the bottom right.
Tapping Delete removed the test alarm at once, with no confirmation dialog.
Save behaviour and discard-on-dismiss behaviour were not tested.

## World clock tab

The top shows `digital_clock` with the home time in large text.
`current_date` shows the home date under it.
`date_and_next_alarm` at the same line summarises the next alarm.
With no cities added, a plain TextView reads "No locations".
The FAB is `fab` "Add city".
Tapping it opens a full-screen city search page.
The field `open_search_view_edit_text` carries the hint "Search for a city".
`search_empty_view` shows the same text as an empty-state placeholder.
A Back ImageButton sits at the field left.
After typing, `open_search_view_clear_button` "Clear text" appears at the field right.
Result rows are clickable LinearLayouts.
Each row shows `city_name` as "<city>, <region>, <country>".
`city_time` at the row right shows that city's local time.
No city was added during the study, so the World clock stayed empty.

## Timers tab

Timers show as a two-column card grid.
FAB `fab` "Add timer" sits at the bottom right.
Each idle card has a `timer_label` TextView at the top left.
Tapping the label opens a rename dialog.
The dialog field is `label_input_field` with hint "Timer name".
Its buttons are `button2` "Cancel" and `button1` "OK".
A `delete_button` X at the card top right is described "Delete <label>".
`timer_text` shows the duration in the card centre.
`play_pause_button` under it is described "Start <label>" with a play triangle.
Starting a timer changes its card in place, with no page change.
The play triangle becomes pause bars.
A progress ring fills around the remaining time.
A "+1:00" pill and a circular reset button appear under the ring.
Reset restores the full duration and the idle play state.
This reset path was tested and verified on one preset.
Deleting a timer shows a bottom snackbar "Alarm deleted" with an Undo action.
Preset labels and durations from the test device are absent from these notes.
The timer list was verified unchanged after the tests.

## Add timer sheet

The FAB opens a setup sheet over the grid.
A `touch_outside` area dismisses it.
Three TextViews `hour_text`, `minute_text`, and `second_text` start at "00".
Labels under them read Hours, Minutes, Seconds.
Preset Buttons `timer_preset_1` to `timer_preset_4` read "1m", "5m", "10m", "15m".
`timer_start_button` "Start" spans the width under the presets.
A numeric keypad follows with `timer_setup_digit_0` to `timer_setup_digit_9`, a "00" key, and `timer_setup_delete` "Backspace".
The Start button was not tapped, so no new timer was created.

## Stopwatch tab

Idle state shows `stopwatch_time_text` reading "00:00.00".
Its format is minutes, seconds, and centiseconds.
One wide pill Button `start_stop_button` "Start" sits under the time.
While running, the pill is replaced by three stacked full-width buttons.
From screenshots, top to bottom: Stop in an accent fill, Reset, and Lap.
Running-state button ids were not captured because a dump returned a neighbouring pager tab.
Start, stopwatch reset, and back-to-idle were tested.
Reset returned the display to "00:00.00" with the Start pill.

## Bedtime tab

A Schedule card sits at the top with `card_title` "Schedule".
`bedtime_label` and `wake_label` head the two time buttons.
`bedtime_clock` and `wake_clock` are Buttons showing the set times.
`sleep_duration` summarises the window and alarm state under them.
A "Recent bedtime activity" card follows.
Its action `card_action_button` is described "View more bedtime activity options".
An `app_usage_chip` shows phone use time in `chip_total_time`.
Seven `day_graph_0` to `day_graph_6` Views are clickable day columns.
Their descriptions are relative days, ending in "Today" with the selected flag.
`day_label_0` onwards show weekday letters.
Bedtime times and durations from the test device are absent from these notes.
Tapping the clocks or day columns was not tested.

## Overflow menu

The overflow button opens a popup menu on every tab.
Rows are clickable LinearLayouts with `title` TextViews.
Order observed: Screensaver, Settings, Privacy Policy, Send feedback, Help.
Only Settings was opened.

## Clock Settings page

Settings open from the overflow menu as a preference list.
The Alarms section holds: Dismiss alarm with a, Silence after, Snooze length, Alarm volume, Gradually increase volume, Volume buttons during alarm, and Start week on.
Rows pair `title` with a `summary` showing the current value.
Alarm volume is a slider row with an indented title.
The World clock section holds Style, Display time with seconds, Automatic home clock, Home time zone, and Change date & time.
Automatic home clock carries an explanatory summary about adding a home clock while travelling.
The Timers section holds Timer sound, Gradually increase volume, and Timer vibrate.
The Screensaver section holds Style and Night mode.
Night mode carries a summary about a very dim display for dark rooms.
No setting was changed in the study.

## Not captured in this study

Timer creation through the setup sheet Start button.
Running timer and running stopwatch button ids from dumps.
Alarm edit panel Save behaviour and discard behaviour.
Schedule alarm action and assistant routine flows.
Label and ringtone setting sub-pages from the alarm edit panel.
Toggling existing alarm switches.
Adding an actual world clock city.
Bedtime clock tap targets and day graph taps.
Screensaver display itself and the Privacy Policy, Send feedback, and Help destinations.

## Capture index

Captures are local only and gitignored, same as the other studies.
01-main: Alarms tab with grouped alarm cards.
02-world-clock: World clock tab, empty state.
03-timers: Timers grid, idle cards.
04-stopwatch and 04c-state to 04e-stopwatch-reset: stopwatch idle, running screenshot, reset.
05-bedtime: Bedtime schedule and recent activity cards.
06-overflow and 07-clock-settings to 07c-settings-scroll2: overflow menu, Clock Settings sections.
08-alarm-compose and 09-alarm-edit: time picker, new alarm card, dismiss button.
09b-alarm-edit-page to 09d-after-delete: picker reopened, inline edit panel, test alarm deleted.
10-city-picker and 10b-city-results: city search page and result rows.
11-timer-setup and 11-rename-dialog: timer rename dialog screenshot.
12-state-now and 13-timer-reset-check: running timer card, reset back to idle.
14-timer-add: add timer setup sheet with keypad.
