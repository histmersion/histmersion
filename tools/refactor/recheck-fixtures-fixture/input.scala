val state = SubjectState(items = items)
val other = Thing(items = items)
class Delegating:
  export delegate.{counts, create, detail}
  export other.{counts, create, detail}
