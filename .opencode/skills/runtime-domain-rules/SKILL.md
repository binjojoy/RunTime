---
name: runtime-domain-rules
description: "RunTime domain model rules: Operator and six ServiceClass semantics (cruise factors and dwells), StopType/stopCode rules, network evidence handling, and schedule/traffic honesty. Use when implementing routes, stops, buses, ETAs, tracking, persistence, or domain logic."
---

# RunTime Domain Model Rules

## Operator and ServiceClass
- Decouple Operator from Service Class.
- Operator enum: KSRTC, PRIVATE, OTHER.
- ServiceClass enum (exact 6 required types):
  - ORD  = Ordinary (stops at all passing stops; cruise factor 0.62, default dwell 25s)
  - FSLS = Fare Stage Limited Stop (stops at main/fare-stage stops; cruise factor 0.72, dwell 45s)
  - LS   = Limited Stop (skips minor stops; cruise factor 0.75, dwell 40s)
  - FP   = Fast Passenger (major/key stops only; cruise factor 0.82, dwell 90s on stands)
  - TT   = Town to Town (hub-to-hub brisk service; cruise factor 0.78, dwell 30s)
  - SF   = Super Fast (express stands only; cruise factor 0.88, dwell 120s on hubs)
- Keep the six existing service classes and their documented semantics. Keep operator and service class as separate concepts.

## Stop Classification & Codes
- StopType enum: STAND (major bus stand / depot), MAJOR_HUB (main junction/town), PASSING_STOP (normal stop).
- Stand codes: STAND and MAJOR_HUB nodes have an optional editable `stopCode` (e.g., "AWY", "KDLM", "PBVR", "NPR"). PASSING_STOP nodes keep `stopCode = null` and ALWAYS render their full name.
- Compact cards/headers/summaries use codes when available ("AWY -> KDLM"); timeline rows show full names (with a subtle code tag for stands only).
- Preserve the stop-code rule: only stands and major hubs can have codes; passing stops must have `stopCode = null`.

## Data Honesty & Reliability
- Do not silently treat a failed network request as a successful result containing no data. Distinguish network failure, no results, invalid data and successful responses.
- Do not invent actual bus schedules or live traffic information. Display an estimate, learned pattern or unavailable state according to the evidence available.
- The app must continue to start with an empty database. Do not add sample routes, buses, stops, or journeys to first-run database initialisation.
- Preserve existing user data. Any Room schema changes must have proper, non-destructive migrations. Never use destructive migration as a shortcut.
