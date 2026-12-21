# Observe model progress at host boundaries

Status: accepted for the M9 S7 implementation.

A run's control records a step boundary and the latest observed sign of life. Model clients expose an
observing adapter that reports a turn's start and returned answer. Whole-step clients retain their
`StepClient` capability when observed. The plugin-backed client also forwards progress through the
host's existing `GrantedAiRun` bracket; no plugin SPI method or generation changes.

`Streamed.Watch.progress` reports stdout lines and stderr chunks as they arrive. Stderr is decoded
through the UTF-8 reader into a bounded character buffer and only the configured tail is retained.
It no longer waits for process exit to collect an unbounded byte array. A `CharBuffer` keeps this Java
reader boundary compatible with separation checking and retains split UTF-8 characters correctly.
The scripted launcher reports its available output through the same observer port.

These are observed events, not periodic synthetic heartbeats. A blocked provider or a quiet process
does not become live merely because a timer fired. Once the control has a stop request, further model
progress does not revive it. The watchdog can consume this state without writing to the database
from an output-reader thread. Durable heartbeat and outcome publication remain the supervisor's work.
