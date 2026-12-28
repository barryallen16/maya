# Google Tasks accessibility study requirements

Study date: 2026-12-28.
Device: OnePlus 7T, Android 12, 1080x2400.
Method: ADB `uiautomator dump` plus screenshots, same helper as the WhatsApp study.

Package studied: `com.google.android.apps.tasks`, opened at `.ui.TaskListsActivity`.
The study created one test task in the owner's current list.
It completed and deleted that test task again.
No user task was edited, starred, completed, or deleted.

## Dump notes for this app

Dumps intermittently returned a SystemUI notification window instead of the app window.
Retrying the dump until the app hierarchy appears works.
The bottom widget-free list header also shrinks after scrolling, which moves header button bounds.
Read bounds from a fresh dump right before tapping header buttons.

## Main screen

The toolbar title `multi_list_toolbar_title` reads "Tasks".
At the top right, `selected_account_disc` is a Button described "Signed in as <name> <email>\nGoogle membership.\nAccount and settings."
Its avatar sits in `og_selected_account_disc_apd`.
Under the toolbar is a horizontal list-chip row.
`stars_tab` "Starred" is the first chip.
Each task list chip is a clickable LinearLayout.
Chip descriptions read "<list name>, N active tasks" with a singular form for one.
The selected chip carries the selected flag.
Chip TextViews may carry trailing spaces in dumps.

## List header and task rows

The current list name shows in `task_list_title`.
`sort_order_button` "Change sort order" and `more_options_button` "More options" sit at the header right.
Each task row is a `task_item_layout` FrameLayout.
Its description joins the task name with a details preview when details exist.
`task_name` may wrap over two lines.
`task_details` shows a details preview under the name when present.
`tasks_item_completed_check` is the circle at the row left, described "Mark as complete".
`star_button` at the row right is described "Add star" when unstarred.
The FAB is `tasks_fab` "Create new task" at the bottom right.
Actual list names and task texts from the test account are absent from these notes.

## Completed section

Finished tasks collect under `completed_header`, a clickable RelativeLayout at the list bottom.
It acts as a collapse toggle for the completed group.
A completed row description reads "<name>, Completed task, Completed: <date>".
Completed rows stay hidden until the header is expanded.

## Starred tab

Tapping `stars_tab` filters the view to starred tasks.
The header title becomes "Starred" and the chip gains the selected flag.
With nothing starred, the empty state shows `tasks_empty_state_header` "No starred tasks".
Its body `tasks_empty_state_body` explains starring tasks for easy finding.

## Add task panel

The FAB opens an inline add panel over the list.
A `touch_outside` area dismisses it.
`add_task_title` is the title EditText.
`add_task_change_details` "Add details" sits at the panel left.
`add_task_pick_due_date` "Set date/time" sits next to it.
A `star_button` "Add star" follows.
`add_task_done` "Save" sits at the panel right.
Saving inserts the task at the top of the active list.
The study test task was saved and later deleted.

## Task detail page

Opening a row shows the detail page.
A Back ImageButton sits at the top left.
`star_option` "Add star" and a "More options" ImageView sit at the top right.
`edit_list` shows the current list name as a clickable chip.
`edit_title` is the title EditText.
`edit_details_container` holds `edit_details`, hinted "Add details".
`tasks_edit_deadline_container` holds `edit_deadline_hint` "Add deadline".
This deadline field is separate from the due date below it.
`edit_due_date_container` holds `edit_due_date_hint` "Add date/time".
`edit_subtasks_container` holds `edit_subtasks_add_label` "Add subtasks".
`edit_task_complete_button` at the bottom right reads "Mark completed" for an open task.
On a completed task the same button reads "Mark uncompleted".
The detail overflow menu has a single item, "Delete".
Deleting from detail removes the task at once, with no confirmation dialog.
It returns straight to the list.

## Date picker

Tapping "Add date/time" opens a Material date picker dialog.
The panel uses `parentPanel` and `customPanel` containers.
The calendar is `dtp_calendar` with a scrollable `day_picker_view_pager`.
Day cells are clickable Views labelled by day number.
`prev` "Previous month" and `next` "Next month" ImageButtons sit at the calendar top corners.
`dtp_time_layout` carries `dtp_time_label` "Set time".
`dtp_repeat_layout` carries `dtp_repeat_label` "Repeat".
Buttons are `dtp_cancel` "Cancel" and `dtp_done` "Done".
The study cancelled out of the picker without setting a date.
The deadline picker behind "Add deadline" was not opened.

## Sort menu

`sort_order_button` opens a bottom sheet titled "Sort by".
Items use `task_list_menu_item_text` in this order: My order, Date, Deadline, Starred recently, Title.
The active sort carries the selected flag on its row.
No sort was applied during the study.

## List options menu

The list header `more_options_button` opens a bottom sheet.
`rename_list_option` "Rename list" is the first item.
`delete_list_option` holds `delete_list_option_title` "Delete list".
On the default list it also shows `delete_default_list_hint` "Default list can't be deleted".
`delete_all_completed_tasks_option` "Delete all completed tasks" is the last item.
No menu action was tapped.

## Account sheet

Tapping the account button opens the Google account panel.
`og_bento_toolbar_close_button` "Close" sits at the top right.
`og_compact_header_avatar` is described "Edit my info".
`og_compact_header_text_container` shows the active account name and email.
A "Manage your Google Account" button sits below the header.
Available accounts are clickable `og_bento_available_account_root` rows for switching.
Account names and emails from the test device are absent from these notes.

## Without opening the app

The official Google Tasks API is the server-side path, the same backend Gemini uses.
It covers task lists and tasks over HTTPS with OAuth2: list, create, read, update, delete, complete, subtasks, notes, and due dates.
An agent with a stored user refresh token can do all of that with no UI at all.
The public API does not document the star flag or the newer deadline field.
Those two fields likely still need the UI until the API exposes them.
No live API call was made in this study, since it needs OAuth credentials.

On-device paths that skip the list screen still open app UI:
A manifest launcher shortcut "New task" (`manifest_new_task_shortcut`) fires action `com.google.android.apps.tasks.NewTask` to `TrampolineActivity`.
Shell startups of that intent are denied because the activity is not exported.
Only the launcher and system can fire it, so an accessibility agent would long-press the icon.
The app also declares an `AddTask` intent action, used by Assistant and widgets.
A plain shell start of that action had no visible effect in the test.

A large list widget exists and one instance is bound on this launcher.
Its provider is `ListWidgetProvider` with a `ListWidgetConfigureActivity` setup, plus a `NewTaskWidgetActivity` component.
Widget taps open app activities, so the widget is a shortcut, not a headless editor.

Reminder notifications are handled in-app.
Declared actions include `SHOW_NOTIFICATION` and `ActionReschedule`.
Completing or rescheduling from a reminder notification does not need the list screen open.
This was read from the package manifest, not live-tested.

Not available in this app:
No Quick Settings tile service exists in the package, and no Tasks tile is in `sysui_qs_tiles`.
No public ContentProvider serves tasks; only a sync stub provider is declared.
No custom deep-link schemes exist beyond http and https.

## Not captured in this study

Deadline field picker behind "Add deadline".
Subtask creation and nesting.
Repeat and time sub-pickers inside the date picker.
Renaming or deleting a list, and deleting all completed tasks.
Applying a sort order.
Starring a task.
Completing a task from the list circle tap.
Moving a task to another list from `edit_list`.
Switching Google accounts in the account sheet.
Widget interactions and a live reminder notification.
Any live Tasks API call.

## Capture index

Captures are local only and gitignored, same as the other studies.
01-main: list chips, list header, task rows, FAB.
02-add-row and 02b-state to 02e-list: add panel, test task typed and saved at list top.
03-task-detail: detail page fields and Mark completed button.
04-date-picker: Material date picker with time and repeat rows.
05-detail-overflow: detail overflow with single Delete item.
06-completed and 06b-list-bottom to 06c-completed-expanded: completed section, expanded completed row.
07-completed-detail to 07c-after-delete: completed detail, overflow, test task deleted.
10-sort-menu: Sort by sheet.
11-list-menu: list options sheet with rename, delete, and delete-completed items.
12-starred: Starred tab empty state.
13-account: Google account sheet structure.
09-shortcut-intent: denied shortcut intent start from shell.
