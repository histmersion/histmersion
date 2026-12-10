# 0049. Service output closure during stop is an expected end of input

- Status: accepted
- Date: 2026-12-10

Destroying a Java child process closes its output pipe while its reader may still be
draining. A reader paused in its consumer can resume after `stop()` and receive
`IOException: Stream closed` instead of end of input. The child can still be alive during
the termination grace, so checking only `isAlive` does not identify this shutdown race.

`Service.open` shares a local atomic stop-intent flag with its process controller and
reader. `stop()` sets it before destroying the child. Only a pipe read that fails with
`IOException` after stop has begun becomes end of input. Consumer failures and read
failures before stop still propagate. Closing input and joining the reader remain part
of the same service scope.

The flag does not prevent repeated stop attempts: a stop interrupted during the grace
must still allow the final cleanup to terminate the child.
