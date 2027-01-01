# Log diagnosis hard constraints

When diagnosing issues from pulled device logs, follow both constraints before writing root causes, logging issues, or proposing fixes.

1. Read the full text logs for every device under investigation.
   Do not rely on keyword greps, summaries, or only the last few hundred lines.
2. Actually listen to every voice and TTS `.wav` clip linked to the logs.
   Do not infer what the user said from the STT transcript alone.

Reading the complete logs and hearing every clip lets you separate STT errors, background speech, translation mistakes, dialogue state traps, and executor failures before changing code.
If a session stops before all clips are heard, list the exact clip count that was heard and the exact clips still unheard.
