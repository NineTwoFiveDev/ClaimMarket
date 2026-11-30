Compile-time copy of ClaimMe's public API (`dev.ninetwofive.claimme.api`, API version 1, ClaimMe 1.1.0).

ClaimMe is not published to a Maven repository, so these interfaces are compiled against but never packaged:
at runtime the classes come from the installed ClaimMe jar. Only update them from a released ClaimMe, and only
call methods added after API version 1 behind a `ClaimMeApi#apiVersion()` check.
