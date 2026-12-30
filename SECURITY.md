# Security

## Reporting a problem

Found a way BYD Pulse, its update check, or its `pulse.m1ckyb.com` report/backup service could be
abused? Please don't open a public issue. Report it privately here:

**[Report a vulnerability](https://github.com/m1ckyb/BYDPulse/security/advisories/new)**

Say what you found, which version, and how to reproduce it. You'll get an answer within a week.
Once it's fixed and released, you're credited in the release notes unless you'd rather not be.

## What counts

* The app (`au.m1ckyb.bydpulse`), for example another app on the car being able to make BYD Pulse
  switch a safety system off or move hardware outside Park.
* The background helper script and the install, update and remove paths.
* The update check and download.
* Anything sent off the car (`pulse.m1ckyb.com` car reports & zero-knowledge AES-256-GCM backups;
  see Privacy in the README).

## Versions

Only the latest release gets fixes. Update from About > Check for update.

## BYD's own software

Problems in the car's own system (DiLink, BYD apps, firmware) are BYD's to fix, not this
project's. Report those to BYD. If you're not sure which side a problem is on, use the private
report above and we'll work it out.
