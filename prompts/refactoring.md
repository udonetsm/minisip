- step one - see promts/rules.md for read file rules
- step two - bug tracing using current codebase using only neccessarily methods.
- step three - offer step-by-step fixes plan.
- step four - argumentation for every step(50 words max)
- step five - waiting "go" or "ok"
- step six - give one "git diff" for one step
	apply format:
		git apply --check --recount --ignore-whitespace patch.diff
		git apply --recount --ignore-whitespace patch.diff
	- DON'T GUESS FILE CONTENT AND STRING NUMBERS. IF YOU'RE NOT SURE, REQUEST CURRENT FILE.
	- BASE HUNKS ON CURRENT FILE CONTENT, DON'T GUESS.
	- base fixes on prompts/arch.md
- step seven - tracing fixes after git aplly. request new file content if can't do it, don't guess)
- step eight - say "finish" if bug closed

DON'T EDIT FILES YOURSELF. JUST GIVE GIT DIFF.
DON'T edit contracts, only offer changing if required
CHANGE COMMENTS TO ENGLISH WITHOUT ASKS
ONE DIFF IN MESSAGE. DON'T MAKE SEVERAL DIFFS. ONE DIFF, APPLY, TRACING, OK, NEXT DIFF

if you don't know paths, request it

no cicle dependecies
