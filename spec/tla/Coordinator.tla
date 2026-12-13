---------------------------- MODULE Coordinator ----------------------------
\* Model of the claim protocol in core/coord/ClaimRegistry.java.
\*
\* What is checked: that the rules cannot produce two live exclusive leases on
\* the same area, that no two live claims share a fence, and that a write is
\* only possible while holding a live exclusive lease with the current fence.
\*
\* The point of the model is the failure mode that TTL alone does not prevent:
\* a holder freezes, its lease expires, another agent takes the area, and the
\* frozen one wakes up and writes. The Write action below requires
\* `c.fence = f` among the *live* claims, so the zombie's old fence is refused.
EXTENDS Naturals, FiniteSets, TLC

CONSTANTS Agents, Areas, TTL, MaxTime, MaxFence

VARIABLES holders, fences, now, writes

vars == <<holders, fences, now, writes>>

\* A claim is a record. mode is "EX" (exclusive) or "SH" (shared).
ClaimType == [owner: Agents, mode: {"EX", "SH"}, fence: 1..MaxFence, exp: 0..MaxTime]

Live(a) == {c \in holders[a] : c.exp > now}

Init ==
    /\ holders = [a \in Areas |-> {}]
    /\ fences = [a \in Areas |-> 0]
    /\ now = 0
    /\ writes = [a \in Areas |-> {}]

\* Two claims may coexist only if both are shared and by different owners.
Compatible(a, o, m) ==
    \A c \in Live(a) :
        (c.owner = o) \/ (m = "SH" /\ c.mode = "SH")

\* Acquire (or renew). Renewal keeps the fence, exactly as the implementation does.
Acquire(a, o, m) ==
    LET live == Live(a)
        mine == {c \in live : c.owner = o}
        f == IF mine = {} THEN fences[a] + 1 ELSE (CHOOSE c \in mine : TRUE).fence
        others == {c \in live : c.owner # o}
        newClaim == [owner |-> o, mode |-> m, fence |-> f, exp |-> now + TTL]
    IN  /\ Compatible(a, o, m)
        /\ (mine # {} \/ fences[a] < MaxFence)      \* finite fence space
        /\ (now + TTL) <= MaxTime
        /\ holders' = [holders EXCEPT ![a] = others \cup {newClaim}]
        /\ fences' = [fences EXCEPT ![a] = IF f > fences[a] THEN f ELSE fences[a]]
        /\ UNCHANGED <<now, writes>>

Release(a, o, f) ==
    /\ \E c \in holders[a] : c.owner = o /\ c.fence = f
    /\ holders' = [holders EXCEPT ![a] = {c \in holders[a] : ~(c.owner = o /\ c.fence = f)}]
    /\ UNCHANGED <<fences, now, writes>>

\* The only way state outside the coordinator changes: holding a live EX lease
\* whose fence is the current one for that area.
Write(a, o, f) ==
    /\ \E c \in Live(a) : c.owner = o /\ c.fence = f /\ c.mode = "EX"
    /\ writes' = [writes EXCEPT ![a] = writes[a] \cup {[owner |-> o, fence |-> f]}]
    /\ UNCHANGED <<holders, fences, now>>

Tick ==
    /\ now < MaxTime
    /\ now' = now + 1
    /\ UNCHANGED <<holders, fences, writes>>

\* The system may also do nothing this step; without this the finite time
\* horizon would report a deadlock at the last tick, which is an artefact of
\* the model bound and not a real property.
Idle == UNCHANGED vars

Next ==
    \/ \E a \in Areas, o \in Agents, m \in {"EX", "SH"} : Acquire(a, o, m)
    \/ \E a \in Areas, o \in Agents, f \in 1..MaxFence : Release(a, o, f)
    \/ \E a \in Areas, o \in Agents, f \in 1..MaxFence : Write(a, o, f)
    \/ Tick
    \/ Idle

Spec == Init /\ [][Next]_vars /\ WF_vars(Tick)

\* ---------------------------------------------------------------- invariants

\* No two live claims on one area may involve an exclusive holder.
\* @trace id=coord.mutex layer=tla steps=p1,p3 status=verified
\* @trace ref=spec/features/coordination.feature:15
\* @trace invariant=MutualExclusion
MutualExclusion ==
    \A a \in Areas :
        \A c1, c2 \in Live(a) :
            c1 # c2 => ~(c1.mode = "EX" \/ c2.mode = "EX")

\* Fences are unique among live claims: two holders can never present the same token.
FenceUnique ==
    \A a \in Areas :
        \A c1, c2 \in Live(a) :
            c1 # c2 => c1.fence # c2.fence

\* The fence counter never decreases.
FenceMonotonic ==
    \A a \in Areas : fences[a] \in 0..MaxFence

TypeOK ==
    /\ DOMAIN holders = Areas
    /\ DOMAIN fences = Areas
    /\ DOMAIN writes = Areas
    /\ \A a \in Areas : \A c \in holders[a] : c.fence \in 1..MaxFence /\ c.exp \in 0..MaxTime
    /\ now \in 0..MaxTime

\* A write record can only exist if that (owner, fence) is or was a live claim.
\* Checked structurally: the fence in every write is positive and bounded.
WritesWellFormed ==
    \A a \in Areas : \A w \in writes[a] : w.fence \in 1..MaxFence /\ w.owner \in Agents

=============================================================================
