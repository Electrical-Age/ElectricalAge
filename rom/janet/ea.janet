# The computer's standard library: a scheduler of tasks (fibers) that sleeps the CPU while every task waits, the
# REPL on the terminal as one of those tasks, and the bus, device, light and drive calls. Compiled at boot into the
# root environment; the REPL and programs run in environments made from it.

(def bus/types "Packet types by number." {1 :signal 2 :press 3 :power 4 :write 5 :read 6 :reply 7 :fault 8 :arrive 9 :data})
(def- type-ids (invert bus/types))
(def bus/colours "The 16 colour channels, as the dyes (0 white .. 15 black)."
  [:white :orange :magenta :light-blue :yellow :lime :pink :gray
   :light-gray :cyan :purple :blue :brown :green :red :black])
(def- colour-ids (invert bus/colours))

# ---- the scheduler

(def- ready @[])       # [fiber value] to resume next
(def- sleepers @[])    # [until fiber]
(def- waiters @[])     # [pred fiber until]: waiting for a packet
(def- handlers @[])    # [pred f env]: a task (in env) for every packet that matches
(def- joiners @{})     # fiber -> the fiber waiting for it to end
(var- repl-eval nil)   # the REPL's form being evaluated (Break stops it)
(def- tasks @{})       # every task alive -> true
(var- broke nil)       # a Break already stopped the task that was running
(var- break-pending nil) # Break was pressed; the screen's (break tab) says for which tab
(def- procs @{})       # window -> @{:name :env :tab}: processes, each with a window of its own (:tab is the window)
(var- root-env-of-os nil) # the environment the stdlib was compiled in (processes start from it)
(var- repl-env nil)    # the REPL's environment (tab 1)
(def- system @{})      # the REPL task, which Break leaves alone
(def- display-in @"")  # bytes from the screen not yet read as lines
(def- display-out @"") # messages for the screen not yet sent (its channel was full)
(def- outputs @[])     # [buffer tab log colour]: print output to move into a log
(def- ui-handlers @{}) # [window id] -> the function for its events
(def- win-handlers @{}) # window -> @{:close f :move f :pick f}: a window's own events
(def- win-sizes @{})   # window -> [cw ch]: its content's size as last opened, placed or reported
(def- line-waiters @{}) # tab -> the task waiting in getline for a line typed there
(def- repl-tabs @{})   # tabs with a REPL (their line is element 2)
(def- line-taken @{})  # tab -> the last submission a getline took there
(def- asks @{})        # window -> its requesters not yet answered, [message handler], the first of them shown
(def- minimized @{})   # windows minimised to icons, as last reported or asked

(defn ticks "The computer's clock: game ticks it has run (20 a second)." [] (ea/ticks))
(defn now "The computer's clock in seconds." [] (/ (ea/ticks) 20))
(defn world-time
  "The world's time, as the menu bar shows it: {:day :hour :minute :ticks}. ticks counts on from day to day (24000 a
  day, 1000 an hour); it jumps when players sleep, and goes back if an operator sets the time."
  []
  (def ticks (ea/world-time))
  (def t (+ ticks 6000))   # (the world begins at 6:00)
  (def of-day (mod t 24000))
  {:day (math/floor (/ t 24000)) :hour (math/floor (/ of-day 1000)) :minute (div (* 60 (mod of-day 1000)) 1000)
   :ticks ticks})

(defn spawn
  "Run (f ;args) as a task of its own, beside the others; returns its fiber."
  [f & args]
  (def fib (fiber/new (fn [] (f ;args)) :yerid))   # yields, errors, Break (user8), breakpoints; its env inherited
  (put tasks fib true)
  (array/push ready [fib nil])
  fib)

(defn join
  "Wait for a task (what spawn returned) to end; returns its result, or raises its error. One task may wait for another."
  [task]
  (def [how r] (yield [:join task]))
  (if (= :ok how) r (error r)))

(defn sleep
  "Wait s seconds of the computer's time; other tasks run meanwhile."
  [s]
  (yield [:sleep (+ (ea/ticks) (max 1 (math/ceil (* 20 s))))]))

(defn- print-error [err fib]
  (if fib (debug/stacktrace fib err "") (eprint "error: " err))
  (flush))

(def- failed @[])      # [fiber error window] of tasks whose crash box came up: kept for Probe (the last 10)
(def- paused @{})      # task -> the place it is stopped at, [window file line], until Probe lets it go on
(var- running nil)     # the task having its turn
(def- stepping @{})    # task -> how far it runs before it stops again (Probe's; the scheduler runs it by probe/run)
(def- breaks @{})      # source file -> @{line true}: Probe's breakpoints
(var- probe-call nil)  # (name & args): a function of Probe's, loaded when first needed
(var- fault nil)       # (task error): a crashed task's box
(def- faults @{})      # window -> how many of its program's tasks crashed since its box came up
(def- ignored @{})     # window -> @{where: until when crashes there stay quiet}, those ignored

(defn- proc-of "The window of the program a task belongs to, or nil (the first Shell's)." [f]
  # (the nearest: a Shell inside a program has an environment made from the program's)
  (var e (fiber/getenv f))
  (var w nil)
  (while (and e (nil? w))
    (set w (find |(= e (get-in procs [$ :env])) (keys procs)))
    (set e (table/getproto e)))
  w)
(defn- window-of "The window of the program a task belongs to (the first Shell's: 1)." [f] (or (proc-of f) 1))

(defn- finish [f result]
  (put tasks f nil)
  (put stepping f nil)
  (put system f nil)
  (if-let [j (get joiners f)]
    (do (put joiners f nil) (array/push ready [j result]))
    (when (= :error (result 0))
      (print-error (result 1) (result 2))
      (unless (= "stopped by Break" (result 1)) (fault f (result 1))))))

(defn- park [f req]
  (match req
    [:sleep until] (array/push sleepers [until f])
    [:packet pred until] (array/push waiters [pred f until])
    [:line t] (put line-waiters t f)
    [:join g] (if (= :new (fiber/status g)) (put joiners g f)
                (case (fiber/status g)   # (it may have ended before anyone asked)
                  :dead (array/push ready [f [:ok (fiber/last-value g)]])
                  :error (array/push ready [f [:error (fiber/last-value g) g]])
                  :user8 (array/push ready [f [:error "stopped by Break" g]])
                  :interrupted (array/push ready [f [:error "stopped by Break" g]])
                  (put joiners g f)))
    _ (array/push ready [f nil])))

(defn- step [f v]
  (set running f)
  (def stepped (get stepping f))
  (def r (if (get stepping f) (probe-call 'probe/run f v) (ea/run f v (get system f))))
  (def status (fiber/status f))
  (case (if (and (get system f) (index-of status [:user8 :interrupted])) :kept status)
    :dead (finish f [:ok r])
    :error (finish f [:error r f])
    # (Break came just as a system task marked itself: it goes on. Later than that, ea/run keeps Break off it: the
    # Shell's own work once ended here half done, and it took no line again)
    :kept (array/push ready [f nil])
    :user8 (do (set broke true) (finish f [:error "stopped by Break" f]))
    :interrupted (do (set broke true) (finish f [:error "stopped by Break" f]))
    # (at a breakpoint, or (debug) in a program: it waits for Probe. One still stepping has only used up its turn)
    # (a breakpoint stops one task of a program at a time: else one in a bus/on handler piled up a task a packet)
    :debug (let [place [(window-of f) ;(array/slice (or (ea/where f) [nil 0]) 0 2)]]
             (if (or (get stepping f) (and (not stepped) (index-of place (values paused)))) (array/push ready [f nil])
               (do (put paused f place) (spawn probe-call 'probe/open f))))
    (park f r)))

(defn- drop-fiber [f]
  (defn keep [l i] (def k (filter |(not= f ($ i)) l)) (array/clear l) (array/concat l k))
  (keep sleepers 1)
  (keep waiters 1)
  (put paused f nil)
  (put stepping f nil)
  (eachp [t w] line-waiters (when (= w f) (put line-waiters t nil))))

(defn- stop-tasks [stop]
  (each f stop
    (drop-fiber f)
    (put tasks f nil)
    # (a task waiting on it, a Shell's line among them, hears it stopped rather than waiting for good)
    (when-let [j (get joiners f)]
      (unless (index-of j stop) (array/push ready [j [:error "stopped by Break" f]])))
    (put joiners f nil))
  (def keep (filter |(not (index-of ($ 0) stop)) ready))
  (array/clear ready)
  (array/concat ready keep))

(defn- on-break
  "The REPL's Break (tab 1): it stops the REPL's form if one is running; else every program's task, and the bus
  handlers they set. A Break that interrupted a running task has already stopped it."
  []
  (if broke (set broke nil)
  (if (and repl-eval (get tasks repl-eval))
    (stop-tasks [repl-eval])
    (do
      (def stop (filter |(not (get system $)) (keys tasks)))
      (stop-tasks stop)
      (array/clear handlers)
      (print "\nBreak: stopped " (length stop) " task" (if (= 1 (length stop)) "" "s") " and the bus handlers.")
      (flush)))))

(defn- packet [t]
  {:target (t 0) :source (t 1) :type (get bus/types (t 2) (t 2)) :index (t 3) :value (t 4)})

(defn- accepts "Whether a program's filter takes packet p; [:failed why] if it crashed (it runs in the scheduler)." [pred p]
  (def fib (fiber/new (fn [] (pred p)) :ai))
  (def r (resume fib))
  (if (= :dead (fiber/status fib)) r
    (let [at (ea/where fib)]
      [:failed (string (if (= :error (fiber/status fib)) r "a packet filter can't wait")
                       (if at (string " (its filter, line " (at 1) ")") ""))])))
(defn- failed? [r] (and (tuple? r) (= :failed (get r 0))))

(defn- deliver [p]
  (each [pred f env] handlers
    (def r (accepts pred p))
    (cond (failed? r) (fiber/setenv (spawn error (r 1)) env)   # (a crash of its program's)
          r (fiber/setenv (spawn f p) env)))
  (def still @[])
  (each w waiters
    (def r (accepts (w 0) p))
    (cond (failed? r) (array/push ready [(w 1) r]) r (array/push ready [(w 1) p]) (array/push still w)))
  (array/clear waiters)
  (array/concat waiters still))

(defn- wake [t]
  (def s @[])
  (each [until f] sleepers (if (<= until t) (array/push ready [f nil]) (array/push s [until f])))
  (array/clear sleepers)
  (array/concat sleepers s)
  (def w @[])
  (each x waiters (if (and (x 2) (<= (x 2) t)) (array/push ready [(x 1) nil]) (array/push w x)))
  (array/clear waiters)
  (array/concat waiters w))

(defn- next-deadline []
  (var d nil)
  (each [until _] sleepers (when (or (nil? d) (< until d)) (set d until)))
  (each x waiters (when (and (x 2) (or (nil? d) (< (x 2) d))) (set d (x 2))))
  d)

# ---- the screen's channel (the display protocol: one Janet form per line, both ways; the handbook's "The Screen
# Protocol"). Defined before the scheduler, which drains it.

(defn- drop-front "Remove the first n bytes of buffer b, in place (no copy: a full channel made sends quadratic)." [b n]
  (when (> n 0)
    (buffer/blit b b 0 n)
    (buffer/popn b n)))

(defn- display-drain "Send what is waiting for the screen, as far as its channel has room." []
  (unless (empty? display-out)
    (drop-front display-out (ea/display-write display-out))))

(def- quote-str ea/quote)

(defn- fmt [x]
  (cond
    (or (string? x) (buffer? x)) (quote-str x)
    (keyword? x) (string ":" x)
    (number? x) (string/format "%d" (math/round x))
    (= x true) "true"
    (= x false) "false"
    (nil? x) "nil"
    (indexed? x) (string "[" (string/join (map fmt x) " ") "]")
    (quote-str (string x))))

(defn ui/send
  "Send one message to the screen, e.g. (ui/send 'text 1 2 0 0 :white \"hi\"). Messages queue in RAM while the
  screen's channel is full; a task sending a lot waits for it to drain."
  [verb & args]
  (buffer/push display-out "(" (string verb))
  (each a args (buffer/push display-out " " (fmt a)))
  (buffer/push display-out ")\n")
  (display-drain)
  (when (and (> (length display-out) 32768) (fiber/current) (get tasks (fiber/current)))
    (while (> (length display-out) 4096) (sleep 0.05))))

(defn- flush-outputs "Move what tasks printed into their logs." []
  (each [buf t id colour] outputs
    (unless (empty? buf)
      (def s (string buf))
      (buffer/clear buf)
      (ui/send 'append t id colour s))))

(defn- env-in? [e env]
  (var e e)
  (var found false)
  (while e
    (when (= e env) (set found true) (break))
    (set e (table/getproto e)))
  found)

(defn- env-of? [f env] (env-in? (fiber/getenv f) env))

(defn- proc-stop "Stop every task of the process in tab t." [t]
  (def p (get procs t))
  (when p
    (def stop (filter |(and (env-of? $ (p :env)) (not (get system $))) (keys tasks)))   # (a Shell's own line stays)
    (stop-tasks stop)
    (def keep (filter |(not (env-in? ($ 2) (p :env))) handlers))   # its bus/on handlers go with it
    (array/clear handlers)
    (array/concat handlers keep)
    (length stop)))

(defn- forget-window "Everything kept about window w, now closed (the next of its number starts clean)." [w]
  (eachk k ui-handlers (when (= w (k 0)) (put ui-handlers k nil)))
  (each t [win-handlers asks win-sizes minimized faults ignored] (put t w nil)))

(var- probe-closed nil)   # (window): tells Probe a window goes, in case it is its own

(defn- proc-close "Stop the process in tab t and remove its tab." [t]
  (probe-closed t)
  (proc-stop t)
  (def p (get procs t))
  (put procs t nil)
  (put repl-tabs t nil)
  (def keep (filter |(not= t ($ 1)) outputs))
  (array/clear outputs)
  (array/concat outputs keep)
  (def others (filter |(not= t ($ 2)) failed))
  (array/clear failed)
  (array/concat failed others)
  (forget-window t)
  (ui/send 'unwindow t))

(defn- screen-break "Break for tab t: the REPL's (tab 1) or a process's." [t]
  (set break-pending nil)
  (if (get procs t)
    (do
      (if broke (set broke nil))
      (def n (proc-stop t))
      (def p (get procs t))
      (when-let [err ((p :env) :err)]   # (a proc/new-tab process may print nowhere)
        (buffer/push err (string "\nBreak: stopped " n " task" (if (= 1 n) "" "s") ".\n"))))
    (on-break)))

(defn- about
  "The system menu's About: a small window naming the machine and the system."
  []
  (def w 254)
  (ui/send 'window w 20 7 40 7 "About Dynamo" [:close :drag])
  (ui/send 'text w 1 2 1 :yellow "Dynamo 1.0")
  (ui/send 'text w 2 2 2 :light-gray "Grid Cooperative Computing, 1991")
  (ui/send 'text w 3 2 4 :gray "Kernel ROM 1.4 with Janet 1.41.2")
  (put win-handlers w @{:close (fn [] (put win-handlers w nil) (ui/send 'unwindow w))})
  (ui/send 'activate w))

(def- NOTICE 253)
(var- notice nil)   # the "insert a disk" window's task, while it is up
(defn- close-notice []
  (when notice
    (set notice nil)
    (forget-window NOTICE)
    (ui/send 'unwindow NOTICE)))

(var- screen-hello nil)      # the screen's hello (Wire 2): version, modes, pens, limits, key names
(var- screen-operator nil)   # the name of the player operating the computer, or nil
(def- screen-errors @[])   # the screen's last refusals (Wire 2's error messages), not printed: printing made more
(defn ui/errors "The screen's last refusals, newest last: [error verb w id why] each (16 at most)." [] screen-errors)
(defn ui/wire "The screen's hello: a struct of :version, :modes, :pens, :max-message ... :keys (nil before it came)." []
  screen-hello)
(defn ui/operator "The name of the player operating the computer now (the first with its screen open), or nil." []
  screen-operator)

(defn- screen-event [m]
  (when (tuple? m)
    (case (m 0)
      'wire (set screen-hello (merge {:version (get m 1)} (struct ;(tuple/slice m 2))))
      'operator (set screen-operator (if (get m 1) (get m 2)))
      'error (do (array/push screen-errors m) (when (> (length screen-errors) 16) (array/remove screen-errors 0)))
      nil))
  (when (and (tuple? m) (> (length m) 2) (number? (m 1)) (number? (m 2)))
    (def f (get ui-handlers [(m 1) (m 2)]))
    (case (m 0)
      'submit (when (string? (get m 4))
                (if-let [w (get line-waiters (m 1))]
                  (do (put line-waiters (m 1) nil)   # a getline was waiting for it
                      (put line-taken (m 1) (get m 3 0))
                      (ui/send 'busy (m 1) (m 2) (get m 3 0) true)
                      (ui/send 'busy (m 1) (m 2) (get m 3 0) false)
                      (array/push ready [w (m 4)]))
                  (when f (spawn f (m 4) (get m 3 0)))))
      'press (when f (spawn f))
      'select (when (and f (number? (get m 3))) (spawn f (m 3)))
      'key (when (and (struct? f) (f :key) (string? (get m 3))) (spawn (f :key) (m 3) (get m 4 0)))
      'keyup (when (and (struct? f) (f :keyup) (string? (get m 3))) (spawn (f :keyup) (m 3) (get m 4 0)))
      'click (when (and (struct? f) (f :click) (number? (get m 3)) (number? (get m 4))) (spawn (f :click) (m 3) (m 4)))
      'save (when (and f (string? (get m 4)) (indexed? (get m 5))) (spawn f (get m 3 0) (m 4) (m 5)))
      'stash (when-let [g (get ui-handlers [(m 1) (m 2) :stash])]
               (when (and (string? (get m 4)) (indexed? (get m 5))) (spawn g (get m 3 0) (m 4) (m 5))))
      nil))
  (when (and (tuple? m) (> (length m) 1) (number? (m 1)))
    (def w (m 1))
    (def wh (get win-handlers w))
    (case (m 0)
      'break (screen-break w)
      'close (when (get procs w) (proc-close w))
      # (Wire: the window's close box; a window that says nothing about it ends its process)
      'closed (cond (and wh (wh :close)) (spawn (wh :close))
                    (get procs w) (proc-close w))
      'minimized (put minimized w true)
      'restored (put minimized w nil)
      'moved (when (and (number? (get m 4)) (number? (get m 5)))
               (put win-sizes w [(m 4) (m 5)])
               (when (and wh (wh :move)) (spawn (wh :move) (m 4) (m 5))))
      'pick (when (and wh (wh :pick) (string? (get m 2)) (string? (get m 3))) (spawn (wh :pick) (m 2) (m 3)))
      'answer (let [q (get asks w)
                    [msg f] (or (first q) [])]
                (when (and f (= (get m 2) (msg 2)))
                  (array/remove q 0)
                  (ui/send 'unask w)
                  (unless (empty? q) (ui/send ;((first q) 0)))
                  (when (number? (get m 3)) (spawn f (m 3)))))
      'set (when-let [f (get ui-handlers [w (get m 2)])] (spawn f (get m 3)))
      'open (when-let [f (get ui-handlers [w (get m 2)])] (spawn f))
      nil))
  # the system menu's own items (window 0)
  (when (and (tuple? m) (= 'pick (m 0)) (= 0 (get m 1)) (= "About Dynamo" (get m 3)))
    (about)))

(var- display-scan 0)   # how far display-in is known to hold no newline (a long event isn't searched again each pass)
(defn- screen-events "Read the screen's events and run their handlers as tasks." []
  (buffer/push display-in (ea/display-input))
  (var start 0)
  (var from display-scan)
  (forever
    (def nl (string/find "\n" display-in from))
    (unless nl (break))
    (def line (string/slice display-in start nl))
    (set start (+ nl 1))
    (set from start)
    (def [ok m] (protect (parse line)))
    (when ok   # (a bad event must not stop the scheduler: it says so on the console)
      (try (screen-event m) ([e] (eprint "screen event " line ": " e)))))
  (drop-front display-in start)
  (set display-scan (length display-in)))

(defn- run []
  (forever
    (when (ea/break?) (set break-pending true))
    (while (def t (ea/recv)) (deliver (packet t)))
    (ea/input)   # (the console takes no input: bytes typed there are dropped, so they can't keep waking it)
    (screen-events)
    (wake (ea/ticks))
    (flush-outputs)
    (display-drain)
    (if (empty? ready)
      (ea/wait (next-deadline))
      (let [batch (array/slice ready)]
        (array/clear ready)
        (each [f v] batch (when (get tasks f) (step f v))))))) # (one earlier in the batch may have stopped it)

# ---- the bus

(defn- type-id [t] (if (number? t) t (or (type-ids t) (error (string "no packet type " t)))))
(defn- channel [c]
  (def n (if (number? c) c (colour-ids c)))
  (if (and n (<= 0 n 15)) n (error (string "no colour channel " c))))

(defn bus/address "The computer's own address (set in its screen), and whether it is on a bus." [] (ea/address))
(var- station-name nil)
(defn bus/name "The name this computer gives on the bus (Prefs' station name), or nil." [] station-name)
(defn bus/set-name "Set the name this computer gives on the bus (nil: none)." [name]
  (set station-name (if (and name (not (empty? (string name)))) (string name))))

(defn bus/send
  "Send a packet from this computer: target (0 everyone, 17-255 a device), type (:power, :write, ... or a number),
  index and value as the type has them. A :data packet's value is a string of at most 64 bytes, for other computers (robots: bot/move and the rest)."
  [target type &opt index value]
  (or (ea/send target (type-id type) (or index 0) (or value 0)) (error "too many packets this tick")))

(defn bus/raw-send
  "Send a packet with any source address (the raw API: it can pretend to be another device)."
  [target source type &opt index value]
  (or (ea/send target (type-id type) (or index 0) (or value 0) source) (error "too many packets this tick")))

(defn bus/level "A colour channel's level, 0..1 (:red, or 0-15)." [c] (ea/level (channel c)))

(defn bus/set
  "Set a colour channel's level, 0..1: it holds until someone else writes it."
  [c level]
  (bus/send (+ 1 (channel c)) :signal 0 level))

(defn bus/wait
  "Wait for a packet for this computer that pred accepts (any, if pred is nil); nil after timeout seconds."
  [&opt pred timeout]
  (def p (yield [:packet (or pred (fn [_] true)) (if timeout (+ (ea/ticks) (math/ceil (* 20 timeout))))]))
  (if (failed? p) (error (p 1)) p))

(defn bus/on
  "Call (f packet) in a task of its own for every packet whose type is type (or that pred accepts, given a function).
  The task belongs to the process that called bus/on; stopping that process forgets the handler."
  [type-or-pred f]
  (def pred (if (function? type-or-pred) type-or-pred
              (let [t (get bus/types (type-id type-or-pred))] (fn [p] (= t (p :type))))))
  (array/push handlers [pred f (curenv)])
  nil)

(defn bus/on-press
  "Call (f index) in a task of its own whenever the button (or panel) at address is pressed."
  [address f]
  (bus/on (fn [p] (and (= :press (p :type)) (= address (p :source)))) (fn [p] (f (p :index)))))

(var- tap-lost 0)
(defn bus/tap
  "The packets on the bus since the last call, whoever they were for, oldest first (this computer's own too), and how
  many were lost: [packets lost]. The first call begins to listen; it ends by itself 2 seconds after the last. One
  listener a computer: two would share the packets. A program that waits for packets of its own uses bus/on or
  bus/wait. At most limit packets (default 64)."
  [&opt limit]
  (def out @[])
  (while (< (length out) (or limit 64))
    (def p (ea/tap 40))
    (if p (array/push out (packet p)) (break)))
  (def n (ea/tap-lost))
  (def lost (max 0 (- n tap-lost)))   # (the port's count isn't saved with the world: it may start again)
  (set tap-lost n)
  [out lost])

(defn bus/handlers-clear "Forget every bus/on and bus/on-press handler." [] (array/clear handlers))

(defn light/set "Light the light (or a button's lamp) at address, 0..1." [address level] (bus/send address :power 0 level))

(defn device/write "Set register reg of the device at address." [address reg value] (bus/send address :write reg value))

(defn device/read
  "Read register reg of the device at address; an error if it doesn't answer within a second."
  [address reg]
  (bus/send address :read reg 0)
  (def p (bus/wait (fn [p] (and (= :reply (p :type)) (= address (p :source)) (= reg (p :index)))) 1))
  (if p (p :value) (error (string "no reply from " address))))

# ---- the robots, over :data packets (mods.eln.robotics.bogie.Protocol): a request's index is the command, its bytes
# [seq ;args]; the answer's index is the command + 0x80, its bytes [seq result ...], and when a move is over + 0xC0.
# A request sent again with the same seq is answered again, not done again

(def- bot-results [:ok :blocked :no-rail :low-power :overheat :claim-denied :unloaded-edge :stasis :invalid :busy :stopped :full :nothing-there])
(def- bot-ways {:down [3 0] :up [3 1] :north [3 2] :south [3 3] :west [3 4] :east [3 5]   # (command, its argument)
                :forward [2 0] :back [2 1] :left [2 2] :right [2 3]})
(var- bot-seq nil)

(defn- bot-next-seq []
  # (begins anywhere: a computer that restarts mustn't take up the numbers it has just used)
  (set bot-seq (+ 1 (mod (if bot-seq bot-seq (+ (ea/world-time) (ea/ticks))) 255))))

(defn- bot-register "The robot's register reg, or nil if it doesn't answer; hear is shown every packet meanwhile." [address reg hear]
  (ea/send address (type-ids :read) reg 0)
  (def p (bus/wait (fn [p] (hear p) (and (= :reply (p :type)) (= address (p :source)) (= reg (p :index)))) 1))
  (if p (p :value)))

(defn- bot-ask
  "Send a robot a command and wait for its answer: [result contents]; for a move that began, for its end too."
  [address op args]
  (if (= 0 (first (ea/address))) (error "this computer needs a bus address first: set it on its screen"))
  (def seq (bot-next-seq))
  (def request (buffer/push-byte @"" seq ;args))
  (def parts @{})
  (var result nil)   # the answer's
  (var end nil)      # the move's
  (var whole nil)    # all parts of the answer are here
  (defn hear [p]
    (def v (p :value))
    (when (and (= address (p :source)) (= :data (p :type)) (> (length v) 1) (= seq (v 0)))
      (cond
        (= (p :index) (+ 0x80 op)) (do
          (set result (get bot-results (v 1) :invalid))
          (if (< (length v) 4) (set whole true)
            (do (put parts (v 2) (string/slice v 4)) (set whole (= (length parts) (v 3))))))
        (= (p :index) (+ 0xC0 op)) (set end (get bot-results (v 1) :invalid))))
    (or whole end))
  (for i 0 4   # (its answer comes within two ticks; a full bus drops packets)
    (when (not (or whole end))
      (ea/send address (type-ids :data) op request)
      (bus/wait hear 0.5)))
  (cond
    end [end nil]
    (not whole) [:no-reply nil]
    (or (not= :ok result) (not (or (<= 2 op 6) (= op 8)))) [result (string ;(map |(get parts $ "") (range (length parts))))]
    (do   # under way: it says when it is over; every 2 s ask, in case that was lost
      (var silent 0)
      (var gone 0)
      (while (not end)
        (when (not (bus/wait (fn [p] (hear p) end) 2))
          (def under-way (bot-register address 10 hear))
          (cond
            end nil
            (nil? under-way) (when (= 3 (++ silent)) (set end :no-reply))
            (= seq under-way) (set silent 0)
            (let [over (bot-register address 8 hear) r (bot-register address 9 hear)]   # (it is over, or forgotten)
              (cond
                end nil
                (and r (= seq over)) (set end (get bot-results r :invalid))
                (= 3 (++ gone)) (set end :no-reply))))))
      [end nil])))

(defn bot/describe
  "What the robot at address says of itself: {:pos [x y z] :facing :north :state :idle :supply 1 :mast 0 :modules [...] :stations [...] ...};
  an error if it doesn't answer."
  [address]
  (def [r text] (bot-ask address 1 []))
  (if (= :ok r) (parse text) (error (string "robot " address ": " r))))

(defn bot/move
  "Drive the robot at address n rails (1 if not given): :forward :back :left :right as it faces, :up :down, or :north
  :south :east :west. Returns when it is there: :ok, or why it stopped (:blocked :no-rail :low-power :unloaded-edge
  :stasis :busy :stopped, or :no-reply)."
  [address way &opt n]
  (default n 1)
  (def [op arg] (or (bot-ways way) (error (string "no way " way))))
  (if (not (and (int? n) (<= 1 n 65535))) (error (string "a move is 1 to 65535 rails, not " n)))
  (first (bot-ask address op [arg (div n 256) (mod n 256)])))

(defn bot/turn "Turn the robot at address :left, :right or :around; returns as bot/move does." [address way]
  (first (bot-ask address 4 [(or (get {:left 0 :right 1 :around 2} way) (error (string "no turn " way)))])))

(defn bot/goto "Send the robot at address to the nearest station of that name on its rails (:invalid: none); returns as bot/move does." [address station]
  (first (bot-ask address 5 (string/bytes (string station)))))

(defn bot/mast "Send the mast of the robot at address n blocks out, 0 to 16 (:invalid: it has none); returns as bot/move does." [address n]
  (if (not (and (int? n) (<= 0 n 16))) (error (string "a mast goes 0 to 16 blocks out, not " n)))
  (first (bot-ask address 6 [n])))

(defn bot/use
  "Use a tool of the robot at address: :saw fells the tree in front of it, from the cut up, into the robot's crates. Returns
  when it is done: :ok, or what went wrong (:nothing-there :full :claim-denied :low-power ..., or :invalid: it has no such tool)."
  [address tool]
  (first (bot-ask address 8 [(or (get {:saw 1} tool) (error (string "no tool " tool)))])))

(defn bot/inventory
  "What the crates of the robot at address hold: {:slots 27 :free 25 :items {\"minecraft:oak_log\" 70}}; an error if it doesn't answer."
  [address]
  (def [r text] (bot-ask address 10 []))
  (if (= :ok r) (parse text) (error (string "robot " address ": " r))))

(defn bot/stop "Stop the robot at address at the next rail; what it was doing ends with :stopped." [address] (first (bot-ask address 11 [])))

# ---- the floppies (A: and B:, FAT12): slurp, spit, file/open and import work on their paths, e.g. "a:/main.janet"

(defn disk/format "Format the floppy in drive (:a or :b, or the ramdisk :ram), erasing it; label it if given (11 letters at most)."
  [drive &opt label]
  (if label (ea/disk-format drive label) (ea/disk-format drive)))
(defn disk/list "The names in a directory (a path, or :a, :b or :ram; default A:/); directories end in /."
  [&opt path]
  (ea/disk-list (case path nil "A:/" :a "A:/" :b "B:/" :ram "RAM:/" path)))
(defn disk/present? "Is there a readable disk in drive (:a or :b; the ramdisk :ram always is)?" [drive]
  (try (do (ea/disk-list (case drive :a "A:/" :b "B:/" :ram "RAM:/")) true) ([_] false)))
(defn disk/stamp
  "A number that changes when the disk in drive (:a, :b or :ram) goes in or out, or this computer writes to it. It
  reads nothing from the disk: a program can look again only when it moved on (the desk does)."
  [drive] (ea/disk-stamp drive))
(defn disk/label "The floppy's label, or nil." [drive] (ea/disk-label drive))
(defn disk/free "Bytes free on the floppy." [drive] (ea/disk-free drive))
(defn disk/delete "Delete a file (or an empty directory)." [path] (ea/disk-delete path))
(defn disk/rename "Rename or move a file on its floppy." [from to] (ea/disk-rename from to))
(defn disk/mkdir "Make a directory." [path] (ea/disk-mkdir path))
(defn disk/exists? "Is there a file at path?" [path]
  (try (do (file/close (file/open path :rb)) true) ([_] false)))

# import finds a:/lib/util as the file a:/lib/util.janet (Janet's own patterns only know relative and system paths)
(array/push module/paths [":all:.janet" :source])

# file/open, slurp and spit say why a floppy refused (no disk, not formatted, write-protected)
(def- core-open file/open)
(defn file/open "Open a file (see the core file/open); on a floppy, an error says why it failed."
  [path &opt mode buffer-size]
  (def f (try (core-open path (or mode :r) ;(if buffer-size [buffer-size] []))
           ([err] (error (string err ": " (ea/disk-why))))))
  (or f (error (string "could not open " path ": " (ea/disk-why)))))
(defn slurp "Read a whole file into a buffer." [path]
  (with [f (file/open path :rb)] (file/read f :all)))
(defn spit "Write contents to a file (mode :wb, or :ab to append)." [path contents &opt mode]
  (with [f (file/open path (or mode :wb))] (file/write f contents)) nil)

# ---- the screen's elements (see the handbook's "The Screen Protocol")

(defn- bound
  "f, to run in the environment of the task that registers it (so what an event's handler prints goes where that
  task prints, not to the Kernel window: AdventurAgent's requester)."
  [f]
  (when f
    (def env (curenv))
    (fn [& args] (fiber/setenv (fiber/current) env) (f ;args))))

(var ui/screen-width "The screen's width in character cells (80 in the 80 x 25 text mode, 120 in 120 x 40)." 80)
(var ui/screen-height "The screen's height in character cells; row 0 is the menu bar." 25)
(var ui/width "A program's window's content width as it opens at most, in cells (the screen less its frame)." 78)
(var ui/height "A program's window's content height as it opens at most, in cells (the screen less the bar and the frame)." 22)
(def ui/modes "The text modes: 80 x 25 (the computer starts in it) and 120 x 40 (Baughn 2026-11-18)." [[80 25] [120 40]])
(defn ui/mode
  "Switch the screen to text mode [w h] (one of ui/modes); windows are kept on it, made smaller if they must be."
  [w h]
  (unless (find |(deep= $ [w h]) ui/modes) (error "the modes are 80 x 25 and 120 x 40"))
  (set ui/screen-width w)
  (set ui/screen-height h)
  (set ui/width (- w 2))
  (set ui/height (- h 3))
  (ui/send 'screen w h))
(def ui/pen-sets "The pen sets for the desk, bar and frames (Prefs)." ["Grid Blue" "Amber" "Paper"])
(defn ui/pens "Draw the desk, the bar and the window frames with pen set name (one of ui/pen-sets)." [name]
  (unless (find |(= $ name) ui/pen-sets) (error (string "the pen sets are " (string/join ui/pen-sets ", "))))
  (ui/send 'pens name))
(var- clock-hours 24)
(defn ui/clock-hours "The hours of the menu bar's clock as last set: 24 or 12." [] clock-hours)
(defn ui/clock "The menu bar's clock: 24 or 12 hours." [hours]
  (unless (or (= hours 12) (= hours 24)) (error "the clock has 12 or 24 hours"))
  (set clock-hours hours)
  (ui/send 'clock hours))
(def ui/standard "The usual window: close box, minimise and depth boxes, size handle, dragged by its title."
  [:close :iconify :depth :size :drag])

(defn ui/window
  "Open window w (1-255) with content cw x ch cells at (x, y), a title and flags (ui/standard, or any of :close
  :depth :size :drag :borderless :backdrop :full). Sent again for an open window it changes the title and flags only:
  where it is belongs to the players, who move and size it on their own screens."
  [w x y cw ch title &opt flags]
  (put win-sizes w [cw ch])
  (ui/send 'window w x y cw ch title (or flags ui/standard)))
(defn ui/place "Move and size window w on purpose (rare: the players place windows)." [w x y cw ch]
  (put win-sizes w [cw ch])
  (ui/send 'place w x y cw ch))
(defn ui/size "Window w's content size [cw ch], as last opened, placed or sized by a player." [w]
  (get win-sizes w [ui/width ui/height]))
(defn ui/unwindow "Close window w." [w]
  (forget-window w)
  (ui/send 'unwindow w))
(defn ui/front "Raise window w." [w] (ui/send 'front w))
(defn ui/back "Lower window w." [w] (ui/send 'back w))
(defn ui/focus "Bring window w forward and give it the keyboard." [w] (ui/send 'activate w))
(defn ui/title "The screen bar's title." [s] (ui/send 'title s))
(defn ui/minimize "Minimise window w to an icon on the desk." [w] (put minimized w true) (ui/send 'minimize w))
(defn ui/restore "Bring window w back from its icon." [w] (put minimized w nil) (ui/send 'restore w))
(defn ui/minimized? "Is window w minimised to an icon?" [w] (truthy? (get minimized w)))
(defn ui/pixmap
  "Make pixmap id (1-4095) from a picture: a struct {:w :h :palette [...] :data \"...\"} (pix/load reads one from a
  .pix file). Palette entries are dyes (:white ...) or \"#rrggbb\"; data has a character a dot, 0-9 then a-z into the
  palette, . clear."
  [id pix]
  (ui/send 'pixmap id (pix :w) (pix :h) (pix :palette) (pix :data)))
(defn pix/load "A picture from a .pix file (a Janet struct {:w :h :palette :data})." [path]
  (def p (parse (string (slurp path))))
  (unless (and (dictionary? p) (number? (p :w)) (number? (p :h)) (indexed? (p :palette)) (string? (p :data)))
    (error (string path ": not a picture")))
  p)
(defn ui/backdrop "The desk's picture: pixmap id (0: none)." [id] (ui/send 'backdrop id))
(defn ui/icon "Window w's icon when it is minimised: pixmap id." [w id] (ui/send 'window-icon w id))
(defn ui/image "Pixmap pic stretched over cells (x, y, cw, ch) of window w." [w id x y cw ch pic]
  (ui/send 'image w id x y cw ch pic))
(defn ui/desk-icon
  "An icon in window w (a backdrop: the desk) at cell (x, y): pixmap pic over a label; a double-click calls (on-open)."
  [w id x y label pic on-open]
  (put ui-handlers [w id] (bound on-open))
  (ui/send 'icon w id x y label pic))
(defn- win-handler [w k f] (put win-handlers w (merge (or (get win-handlers w) @{}) @{k (bound f)})))
(defn ui/on-close "Call (f) as a task when the player clicks window w's close box (else it ends its process)." [w f]
  (win-handler w :close f))
(defn ui/on-move "Call (f cw ch) as a task when a player moves or sizes window w." [w f] (win-handler w :move f))
(defn ui/menus
  "Window w's menus, on the screen bar while it is active and the right button is held: a list of menus, each
  [\"Title\" [\"Item\" \"k\"] nil ...] (nil: a line between items; \"k\": Alt+k picks it). (on-pick menu item) runs as a task."
  [w menus on-pick]
  (win-handler w :pick on-pick)
  (ui/send 'menus w menus))
(defn ui/enable "Grey a menu item out (false) or back (true)." [w menu item on] (ui/send 'enable w menu item on))
(defn ui/ask
  "A requester over window w: a title, a body (it may hold newlines) and buttons; (on-answer i) runs as a task with the
  button's index. The window takes nothing else until it is answered. One asked while another is open comes after it;
  asked again under the same id, it takes the old one's place. kind :fault draws it red."
  [w id title body buttons on-answer &opt kind]
  (def msg (if kind ['ask w id title body buttons kind] ['ask w id title body buttons]))
  (unless (get asks w) (put asks w @[]))
  (def q (get asks w))
  (def i (find-index |(= id (get-in $ [0 2])) q))
  (if i (put q i [msg (bound on-answer)]) (array/push q [msg (bound on-answer)]))
  (when (= msg (get-in q [0 0])) (ui/send ;msg)))
(defn ui/tab
  "Old programs' tab: window t, as big as the screen allows under its bar (a program's usual window)."
  [t title]
  (ui/window t 1 2 ui/width ui/height title))
(defn ui/untab "Close window t (old programs' name)." [t] (ui/unwindow t))
(defn ui/clear "Empty window t." [t] (ui/send 'clear t))
(defn ui/box "A filled rectangle, in cells." [t id x y w h colour] (ui/send 'box t id x y w h colour))
(defn ui/text "A line of text; bg: a background colour." [t id x y colour s &opt bg]
  (if bg (ui/send 'text t id x y colour s bg) (ui/send 'text t id x y colour s)))
(defn ui/log "A scrolling transcript." [t id x y w h] (ui/send 'log t id x y w h))
(defn ui/append "Add text to a log (it may hold newlines)." [t id colour s] (ui/send 'append t id colour s))
(defn ui/line
  "An editable line: the player edits it on their own client; Enter calls (on-submit text seq) as a task."
  [t id x y w prompt on-submit]
  (put ui-handlers [t id] (bound on-submit))
  (ui/send 'line t id x y w prompt))
(defn ui/busy "A line's busy mark for submission seq." [t id seq on] (ui/send 'busy t id seq on))
(defn ui/button "A button: a click calls (on-press) as a task." [t id x y w label on-press]
  (put ui-handlers [t id] (bound on-press))
  (ui/send 'button t id x y w label))
(defn ui/list
  "A list of rows: a click calls (on-select index) as a task; chosen (optional) is a row to show inverted."
  [t id x y w h items on-select &opt chosen]
  (put ui-handlers [t id] (bound on-select))
  (if chosen (ui/send 'list t id x y w h items chosen) (ui/send 'list t id x y w h items)))
(defn ui/raw
  "An area of w by h cells for full-screen programs (games, editors of your own): once clicked, it gets the keyboard.
  A key calls (on-key key mods) as a task: key is the character typed, or a name (\"enter\" \"backspace\" \"tab\"
  \"delete\" \"left\" \"right\" \"up\" \"down\" \"home\" \"end\" \"pageup\" \"pagedown\" \"insert\" \"f1\" .. \"f12\"), or a letter
  with Ctrl or Alt held; mods adds 1 for Shift, 2 for Ctrl, 4 for Alt (0 for a typed character). A click calls (on-click x y), in cells from
  the area's corner. (on-keyup key mods), if given, hears a named key or a letter let go (games: keys held down).
  Draw on it with ui/text and ui/box made after it."
  [t id x y w h on-key &opt on-click on-keyup]
  (put ui-handlers [t id] {:key (bound on-key) :click (bound on-click) :keyup (bound on-keyup)})
  (ui/send 'raw t id x y w h))
(defn ui/remove "Remove an element." [t id]
  (put ui-handlers [t id] nil)
  (ui/send 'remove t id))
(defn ui/dict "Names the screen may complete in window t (0: every window)." [t names] (ui/send 'dict t names))
(defn ui/output
  "Send what tasks running in env print (and eprint, in red) into log id of tab t."
  [env t id]
  (def out @"")
  (def err @"")
  (put env :out out)
  (put env :err err)
  (array/push outputs [out t id :white] [err t id :red])
  env)

(defn alarm "Say something is wrong, in red." [& msg]
  (eprint "ALARM: " ;msg))

(defn spawn-in
  "Run (f ;args) as a task whose environment (its definitions, where it prints) is env."
  [env f & args]
  (def fib (spawn f ;args))
  (fiber/setenv fib env)
  fib)

(defn- eval-form [form env]
  (def thunk (compile form env "repl"))
  (if (function? thunk) (thunk) (error (get thunk :error))))

(defn- core-names [] (ea/names root-env))

# ---- the Shell's plain commands (for people who don't write Lisp yet). A line whose first word is
# one of these, and which doesn't start with "(", runs it with the rest of the line's words; anything else is Janet.

(defn path/resolve
  "path made absolute against directory dir (\"A:/\" by default): \"x.janet\", \"../x\", \"/x\", \"B:\" and
  \"B:/x/../y\" all work; a path ending in / stays a directory."
  [path &opt dir]
  (def p (string path))
  (def cwd (or dir "A:/"))
  (def colon (string/find ":" p))
  (def [drive rest]
    (cond
      colon [(string/ascii-upper (string/slice p 0 colon)) (string "/" (string/slice p (+ colon 1)))]
      (string/has-prefix? "/" p) [(string/slice cwd 0 (string/find ":" cwd)) p]
      [(string/slice cwd 0 (string/find ":" cwd)) (string (string/slice cwd (+ 1 (string/find ":" cwd))) "/" p)]))
  (def parts @[])
  (each w (string/split "/" rest)
    (cond (or (= w "") (= w ".")) nil
          (= w "..") (unless (empty? parts) (array/pop parts))
          (array/push parts w)))
  (def dir? (or (empty? parts) (string/has-suffix? "/" p) (= p "..") (string/has-suffix? "/.." p) (= p ".")))
  (string drive ":/" (string/join parts "/") (if (and dir? (not (empty? parts))) "/" "")))

(defn- shell-path "path made absolute against the Shell's current directory." [env path]
  (path/resolve path (or (env :cwd) "A:/")))

(defn- shell-need [args n usage] (when (< (length args) n) (error (string "usage: " usage))))

(def- shell-commands "The Shell's commands: name -> [usage help (fn [env args])] (filled in below, once edit and the rest exist)." @{})

(defn- shell-words
  "A line's words, with \"double quotes\" keeping spaces in one; nil when it is no command (or starts with \"(\")."
  [text]
  (def t (string/trim text))
  (unless (or (empty? t) (string/has-prefix? "(" t))
    (def words @[])
    (var cur @"")
    (var quoted false)
    (each c t
      (cond
        (= c 34) (set quoted (not quoted))
        (and (or (= c 32) (= c 9)) (not quoted)) (when (> (length cur) 0) (array/push words (string cur)) (set cur @""))
        (buffer/push-byte cur c)))
    (when (> (length cur) 0) (array/push words (string cur)))
    (when (get shell-commands (first words)) words)))

(defn- shell-run [env words]
  (def [_ _ f] (get shell-commands (first words)))
  (f env (array/slice words 1)))

(defn- repl-tab
  "The REPL: tab 1, a log over an editable line. The line is edited on the player's client; Enter sends it, the OS
  echoes it into the log, evaluates each form as a task, and prints the value. A Shell command line (shell-commands)
  runs that command instead."
  [env &opt t name]
  (default t 1)
  (put repl-tabs t true)
  (def p (parser/new))
  (ui/output env t 1)
  (if (= t 1)
    (ui/window t 1 2 ui/width ui/height (or name "Shell"))
    (ui/window t (+ 3 (* 2 (% t 6))) (+ 2 (% t 6)) (- ui/width 12) (- ui/height 6) (or name "Shell")))   # (beside the first)
  (ui/log t 1 0 0 :fill [:fill 1])
  (var taken false)
  (defn on-submit [text seq]
    (put system (fiber/current) true)   # the REPL's own machinery: Break stops what it runs, not it
    (ea/keep)
    (when (= t 1) (close-notice))
    (while taken (sleep 0.05))   # one submission at a time, in order
    (set taken true)
    (ui/busy t 2 seq true)
    (ui/append t 1 :gray (string (if (empty? (parser/state p :delimiters)) "> " "  ") text "\n"))
    (def words (if (empty? (parser/state p :delimiters)) (shell-words text)))
    (if words
      (do   # a command: run as a task like a form, so Break stops it and it may wait for a line
        (def task (spawn-in env shell-run env words))
        (when (= t 1) (set repl-eval task))
        (def res (yield [:join task]))
        (when (= t 1) (set repl-eval nil))
        (flush-outputs)
        (match res
          [:error e f] (buffer/push (env :err) (string (first words) ": " e "\n"))
          _ nil))
      (parser/consume p (string text "\n")))
    (while (parser/has-more p)
      (def form (parser/produce p))
      (def task (spawn-in env eval-form form env))
      (when (= t 1) (set repl-eval task))
      (def res (yield [:join task]))
      (when (= t 1) (set repl-eval nil))
      (flush-outputs)
      (match res
        [:ok v] (do (put env '_ @{:value v}) (buffer/push (env :out) (string/format "%q\n" v)))
        [:error e f] (if (= e "stopped by Break")
                       (buffer/push (env :err) "stopped by Break\n")
                       (with-dyns [:err (env :err)] (debug/stacktrace f e "")))))
    (when (= :error (parser/status p))
      (buffer/push (env :err) (string "parse error: " (parser/error p) "\n"))
      (parser/flush p))
    (flush-outputs)
    (def open (parser/state p :delimiters))
    (ui/line t 2 0 -1 :fill (if (empty? open) "> " (string open "> ")) on-submit)
    # (a getline in the form may have taken a later line: the screen shows a line's latest mark, so end with that one)
    (ui/busy t 2 (max seq (get line-taken t 0)) false)
    # the REPL's own definitions, for completion (and the program's, in a Shell inside one)
    (def outer (table/getproto env))
    (ui/dict t (array/concat (ea/names env) (if (= outer root-env-of-os) [] (ea/names outer))))
    (set taken false)
    (put system (fiber/current) nil))
  (ui/dict 0 (core-names))
  (ui/line t 2 0 -1 :fill "> " on-submit))

(defn- revision [text] (string (hash text)))

(defn- set-breaks "Put Probe's breakpoints into what was just compiled from path; a task being stepped stops at any line." [path]
  (def b (get breaks path))
  (cond (get stepping running) (ea/line-breaks path nil true)
        b (ea/line-breaks path (keys b) true)))

(let [source (get module/loaders :source)]
  (put module/loaders :source (fn [path args] (def env (source path args)) (set-breaks path) env)))

(defn- run-source [src path env]
  (def p (parser/new))
  (parser/consume p src)
  (parser/eof p)
  (while (parser/has-more p)
    (def form (parser/produce p))
    (def thunk (compile form env path))
    (set-breaks path)
    (if (function? thunk) (thunk)
      (error (string path ":" (get thunk :line "?") ": " (get thunk :error)))))
  (when (= :error (parser/status p)) (error (string path ": " (parser/error p)))))

(defn run-file
  "Run a Janet file's forms one after another in this task, so the program may sleep and wait on the bus at its top
  level (dofile would treat a wait as the end of a form). Its definitions go in env; by default in the process's own
  environment if this is the first file it runs (Probe shows them, and its Shell here knows them), else a fresh one."
  [path &opt env]
  (def cur (curenv))
  (def own (and (nil? env) (nil? (cur :program))
                (some (fn [[t p]] (and (= cur (p :env)) (not (get repl-tabs t)))) (pairs procs))))
  (when own (put cur :program path))
  (run-source (slurp path) path (or env (if own cur (make-env cur)))))

(defn load
  "Run a Janet file's forms in the environment of the task that calls it, so its definitions stay there: at the REPL,
  (load \"a:/lib.janet\") defines the file's names in the REPL."
  [path]
  (run-file path (curenv)))

(defn proc/new-tab
  "A window for a process of its own, empty (proc/start puts a log in it): returns its number. The process's
  environment is ((proc/env t)). geometry: [x y cw ch title flags] for ui/window (default: a usual window as big as
  the screen allows)."
  [name &opt geometry]
  (var t 2)
  (while (or (get procs t) (= t 1)) (++ t))
  (when (> t 255) (error "too many processes"))
  (put procs t @{:name name :env (make-env root-env-of-os) :tab t})
  # (a usual window, smaller than the screen and stepped down and right from the last: Files and the like open beside
  # each other; AdventurAgent's look)
  (def k (% (length procs) 6))
  (if geometry (ui/window t ;geometry) (ui/window t (+ 4 (* 3 k)) (+ 3 k) 60 16 name))
  t)

(def proc/new-window "A window for a process of its own: proc/new-tab's newer name." proc/new-tab)
(defn proc/env "The environment of the process in tab t." [t] (get-in procs [t :env]))
(defn- proc-env-of [t] (if (= t 1) repl-env (proc/env t)))

(defn- proc-start [name geometry f & args]
  (def t (proc/new-tab name geometry))
  (def env ((get procs t) :env))
  (ui/log t 1 0 0 :fill :fill)
  (ui/output env t 1)
  (spawn-in env f ;args)
  (ui/focus t)
  t)

(defn proc/start
  "Start a process: (f ;args) as its first task, in an environment of its own, with a window of its own (a log filling
  it) where what it prints goes. Returns its window. Break on that window stops its tasks; its close box ends it."
  [name f & args]
  (proc-start name nil f ;args))

(defn proc/start-window
  "As proc/start, in a window of the given geometry: [x y cw ch title flags] as for ui/window."
  [name geometry f & args]
  (proc-start name geometry f ;args))

(defn shell/new
  "Another Shell window (the first is window 1): its own definitions, history and current directory. Returns its window."
  []
  (var n 2)
  (while (find |(= (string "Shell " n) (get-in procs [$ :name])) (keys procs)) (++ n))
  (def t (proc/new-tab (string "Shell " n)))
  (def env (make-env root-env-of-os))
  (put (get procs t) :env env)
  (put env :cwd "A:/")
  (repl-tab env t (string "Shell " n))
  (ui/focus t)
  t)

# ---- Prefs: saved on the System disk as System/prefs.jdn, put back by the desk at every start

(def prefs/defaults "Prefs as a computer starts without them." {:mode [80 25] :pens "Grid Blue" :clock 24 :name nil})

(defn prefs/file "Where the prefs are kept: System/prefs.jdn on the disk holding the System directory, or nil." []
  (find |(disk/exists? (string $ "backdrop.pix")) ["A:/System/" "B:/System/"]))

(defn prefs/load "The saved prefs over the defaults (the defaults if none are saved or they don't read)." []
  (def dir (prefs/file))
  (def saved (when dir (try (parse (slurp (string dir "prefs.jdn"))) ([_] nil))))
  (merge prefs/defaults (if (dictionary? saved) saved {})))

(defn prefs/apply
  "Put prefs p into effect: the text mode, the pens, the clock, the station name. What doesn't read (a hand-edited
  prefs.jdn) is left as it is."
  [p]
  (def mode (get p :mode))
  (when (and (indexed? mode) (= 2 (length mode)))
    (def [w h] mode)
    (unless (and (= w ui/screen-width) (= h ui/screen-height)) (try (ui/mode w h) ([_] nil))))
  (try (ui/pens (get p :pens "Grid Blue")) ([_] nil))
  (try (ui/clock (get p :clock 24)) ([_] nil))
  (def n (get p :name))
  (bus/set-name (if (bytes? n) n)))

(defn prefs/save "Save prefs p on the System disk (an error says why it couldn't)." [p]
  (def dir (or (prefs/file) (error "no System disk in a drive")))
  (spit (string dir "prefs.jdn") (string/format "%j" (table/to-struct (merge prefs/defaults p)))))

# ---- applications: a directory NAME.app holding main.janet and icon.pix (Baughn 1572655325104832613)

(defn app/dir "The application directory of this task's process (\"A:/Calculator.app/\"), or nil." []
  (dyn :app-dir))

(defn app/name "An application directory's name without .app: \"A:/Calculator.app/\" is \"Calculator\"." [dir]
  (def base (last (filter |(not (empty? $)) (string/split "/" dir))))
  (if (string/has-suffix? ".app" base) (string/slice base 0 -5) base))

(defn app/list
  "The application directories on a drive's disk (:a, :b or :ram): at its top and one directory down, as paths."
  [drive]
  (def root (case drive :a "A:/" :b "B:/" :ram "RAM:/"))
  (def out @[])
  (defn look [dir depth]
    (each n (try (disk/list dir) ([_] @[]))
      (when (string/has-suffix? "/" n)
        (def path (string dir n))
        (if (and (string/has-suffix? ".app/" n) (disk/exists? (string path "main.janet")))
          (array/push out path)
          (when (< depth 1) (look path (+ depth 1)))))))
  (look root 0)
  out)

(defn app/launch
  "Start the application in directory dir as a process of its own (its main.janet, with (app/dir) its directory). One
  runs already: its window comes back and gets the keyboard instead (one of each)."
  [dir]
  (var running nil)
  (eachp [t p] procs (when (= dir (p :app)) (set running t)))
  (if running
    (do (ui/restore running) (ui/focus running) running)
    (do
      (def name (app/name dir))
      (def t (proc/new-tab name))
      (def p (get procs t))
      (put p :app dir)
      (def env (p :env))
      (put env :app-dir dir)
      (ui/log t 1 0 0 :fill :fill)
      (ui/output env t 1)
      (when (disk/exists? (string dir "icon.pix"))
        (def id (+ 3000 t))
        (try (do (ui/pixmap id (pix/load (string dir "icon.pix"))) (ui/icon t id)) ([_] nil)))
      (spawn-in env run-file (string dir "main.janet"))
      (ui/focus t)
      t)))

(defn guide
  "Open the System disk's manual in Guide, the hypertext reader (its icon on the desk does the same)."
  []
  (def dir (find |(string/has-suffix? "Guide.app/" $) (array/concat (app/list :a) (app/list :b) (app/list :ram))))
  (if dir (app/launch dir) (error "no Guide on the disks (it comes on the System disk)")))

(defn proc/list "The processes: [tab name tasks] each." []
  (seq [[t p] :pairs procs] [t (p :name) (length (filter |(env-of? $ (p :env)) (keys tasks)))]))

(defn proc/stop "Stop every task of the process in tab t (its tab stays)." [t] (proc-stop t))
(defn proc/close "End the process in tab t and remove its tab." [t] (proc-close t))

(defn proc/tab "The tab of the process this task belongs to, or nil (the REPL's own tasks: 1)." []
  (proc-of (fiber/current)))

(defn getline
  "Wait for a line typed on this task's tab and return it (with its newline) in a buffer, or in buf if given. At the
  REPL the line is the REPL's own; a process's tab gets a line at its bottom while it waits. The prompt and the line
  are printed too."
  [&opt prompt buf env]
  (def t (or (proc/tab) (if (env-of? (fiber/current) repl-env) 1) (error "getline: this task has no tab")))
  (when (get line-waiters t) (error "getline: another task is waiting for a line on this tab"))
  (def id (if (get repl-tabs t) 2 65000))
  (ui/send 'line t id 0 -1 :fill (or prompt ""))
  (when (= id 65000) (put ui-handlers [t id] (fn [&] nil)))
  (def text (yield [:line t]))
  (if (get repl-tabs t)
    (ui/send 'line t id 0 -1 :fill "> ")
    (ui/remove t id))
  (print (or prompt "") text)
  (flush-outputs)
  (buffer/push (or buf @"") text "\n"))

# ---- editing files: an editor tab (the editor runs on the player's client; a save sends hunks against a revision)

(defn- apply-hunks
  "Apply hunks [start deleted [lines...]] to text: line numbers of the text they were made against (0-based), top to
  bottom; each replaces deleted whole lines with its lines. Out of order or out of range: an error."
  [text hunks]
  (def lines (string/split "\n" text))
  (def out @[])
  (var at 0)
  (each h hunks
    (def [start del ins] h)
    (unless (and (number? start) (number? del) (indexed? ins) (<= at start) (>= del 0) (<= (+ start del) (length lines)))
      (error "a hunk out of range"))
    (array/concat out (array/slice lines at start))
    (each l ins (array/push out (string l)))
    (set at (+ start del)))
  (array/concat out (array/slice lines at))
  (string/join out "\n"))

(defn- ed-file
  "Ed in window t on path: an editor element over the window, its path above it, menus. The text lives on the players'
  clients (Ctrl+S, or the menu's Save, sends hunks against a revision; refused if the file changed on the disk meanwhile).
  On the client that picks them, Save, Run and Close save first, Save As... sends its changes to be kept aside (stash)
  and writes them only under the new name, and Find..., Find next and Go to line... act on its editor (Wire: an editor
  window's own items)."
  [t path]
  (var path path)
  (defn stamp-of [p]
    (def r (path/resolve p))
    (try (disk/stamp (case (string/slice r 0 (string/find ":" r)) "A" :a "B" :b "RAM" :ram)) ([_] nil)))
  (var stamp (stamp-of path))   # the drive's stamp when base was read or written: the same, and the file is still base
  (def text (if (disk/exists? path) (string (slurp path)) ""))
  (when (> (length text) 32768) (error (string path " is too big to edit (32 KB at most)")))
  (var rev (revision text))
  (var base text)       # the text at rev, as last opened or saved
  (var stashed nil)     # the picking display's text for Save As
  (var unsaved false)   # the last save was refused or failed: Close and Run ask first
  (var asks 0)
  (var asking nil)      # the line asking for a name now, or nil
  (defn name-of [p] (last (string/split "/" p)))
  (defn heading [colour s] (ui/text t 1 0 0 colour (string/format "%-60s" s)))
  (defn open-text [p txt]
    (set path p)
    (set stamp (stamp-of p))
    (set base txt)
    (set rev (revision txt))
    (heading :light-gray p)
    (ui/send 'window t 0 0 0 0 (name-of p) ui/standard)   # (open already: only its title changes)
    (ui/send 'editor t 4 0 1 :fill :fill (if (string/has-suffix? ".janet" p) :janet :plain) p rev txt))
  (defn ask-path
    "A line over the path's row asking for a file name; (f path) when one is typed (an empty line cancels)."
    [prompt f]
    (ui/remove t 1)
    (when asking (ui/remove t asking) (put ui-handlers [t asking] nil))   # (one asked at a time: the last one goes)
    (++ asks)
    (def id (+ 100 (% asks 100)))   # (a new line each time: a display keeps what was typed in a line it knew)
    (set asking id)
    (ui/line t id 0 0 :fill (string prompt " ")
             (fn [answer _]
               (ui/remove t id)
               (put ui-handlers [t id] nil)
               (set asking nil)
               (heading :light-gray path)
               (def a (string/trim answer))
               (when (empty? a) (set stashed nil))   # (cancelled: a later Save As starts afresh)
               (unless (empty? a) (f (path/resolve a (string/slice path 0 (+ 1 (or (last (string/find-all "/" path)) 0))))))))
    (ui/focus t))
  (ui/remove t 2)
  (ui/remove t 3)
  (put ui-handlers [t 4]
       (fn [seq b hunks]
         (try
           (do
             # (nothing written to the drive since base: the file is base, and isn't read again; a 32 KB file read and
             # hashed for each save ran a two-chip computer out of memory, lashtear)
             (def same (and stamp (= stamp (stamp-of path))))
             (def now (cond same base (disk/exists? path) (string (slurp path)) ""))
             (def now-rev (if same rev (revision now)))
             (if (not= b now-rev)
               (do (set unsaved true) (ui/send 'conflict t 4 seq now-rev now))
               (do
                 (def new (apply-hunks now hunks))
                 (spit path new)
                 (set stamp (stamp-of path))
                 (set base new)
                 (set rev (revision new))
                 (set unsaved false)
                 (heading :light-gray path)
                 (ui/send 'saved t 4 seq rev))))
           ([err] (set unsaved true) (heading :red (string path ": " err))))))
  (put ui-handlers [t 4 :stash]
       (fn [seq b hunks]
         (set stashed (try (if (= b rev) (apply-hunks base hunks)) ([_] nil)))
         (unless stashed (heading :red "The file changed on the disk meanwhile: save it, then Save As"))))
  # (the third word of an item says what the screen does with the editor first: Wire 2's actions, not labels)
  (ui/menus t [["Project" ["New..." "n" :name 4] ["Open..." "o" :name 4] nil ["Save" "s" :save 4] ["Save As..." "a" :save-as 4]
                nil ["Run" "r" :save 4] nil ["Close" "q" :save 4]]
               ["Edit" ["Find..." "f" :find 4] ["Find next" "g" :find-next 4] ["Go to line..." "l" :go-to-line 4]]]
            (fn [menu item]
              (case item
                "New..." (ask-path "New file:" (fn [p] (ed-file (proc/new-tab (name-of p)) p)))
                "Open..." (ask-path "Open:" (fn [p] (ed-file (proc/new-tab (name-of p)) p)))
                "Save As..." (ask-path "Save as:" (fn [p]
                                                    # (the picking display's text, kept aside; unchanged: the file's)
                                                    (def txt (or stashed base))
                                                    (set stashed nil)
                                                    (try (do (spit p txt) (open-text p txt) (set unsaved false))
                                                      ([e] (heading :red (string p ": " e))))))
                "Run" (if unsaved
                        (ui/ask t 7 "Not saved" "Your changes aren't on the disk. Run the file as it is there?" ["Run" "Cancel"]
                                (fn [i] (when (= i 0) (proc/start (name-of path) run-file path))))
                        (proc/start (name-of path) run-file path))
                "Close" (if unsaved
                          (ui/ask t 7 "Not saved" "Your changes aren't on the disk. Close and lose them?" ["Close" "Keep editing"]
                                  (fn [i] (when (= i 0) (proc/close t))))
                          (proc/close t))
                nil)))
  (open-text path text)
  (ui/focus t)
  t)

(defn edit
  "Open a file in Ed, the editor, in a window of its own (a new file if there is none): menus Project (New, Open, Save,
  Save As, Run, Close) and Edit (Find, Find next, Go to line); Ctrl+S saves, Ctrl+F finds, Ctrl+G goes to a line."
  [path]
  (def t (proc/new-tab (last (string/split "/" path))))
  (ed-file t path))

(defn ed/here
  "Make this process's window Ed on path (Ed.app's main.janet)."
  [path]
  (ed-file (proc/tab) path))

(defn files
  "A tab listing a floppy's files (default A:/): pick one to edit it, or a directory to go into it."
  [&opt dir]
  (default dir "A:/")
  (def t (proc/new-tab (string "files " dir)))
  (defn show [dir]
    (def names (try (disk/list dir) ([e] @[(string e)])))
    (ui/text t 1 0 0 :light-gray (string dir "  (" (length names) ")"))
    (ui/list t 2 0 1 :fill :fill names
             (fn [i]
               (def n (get names i))
               (when n
                 (if (string/has-suffix? "/" n) (show (string dir n)) (edit (string dir n)))))))
  (show dir)
  (ui/focus t)
  t)

# ---- the Shell's commands

(merge-into shell-commands
  {"dir" ["dir [path]" "list a directory"
           (fn [env args]
             (def d (shell-path env (or (first args) ".")))
             (def d (if (string/has-suffix? "/" d) d (string d "/")))
             (def names (disk/list d))
             (print d "  (" (length names) (if (= 1 (length names)) " entry)" " entries)"))
             (def w (+ 2 (max 12 ;(map length names))))
             (def per (max 1 (math/floor (/ (- ui/width 2) w))))
             (var col 0)
             (each n names
               (prin (string/format (string "%-" w "s") n))
               (++ col)
               (when (= col per) (print) (set col 0)))
             (when (> col 0) (print)))]
    "cd" ["cd path" "change the current directory (cd .. goes up, cd B: changes drive)"
          (fn [env args]
            (def d (shell-path env (or (first args) "/")))
            (def d (if (string/has-suffix? "/" d) d (string d "/")))
            (disk/list d)   # (an error if there is no such directory)
            (put env :cwd d)
            (print d))]
    "type" ["type file" "print a file"
            (fn [env args] (shell-need args 1 "type file") (print (slurp (shell-path env (first args)))))]
    "copy" ["copy from to" "copy a file (to a directory: under the same name)"
            (fn [env args]
              (shell-need args 2 "copy from to")
              (def from (shell-path env (args 0)))
              (var to (shell-path env (args 1)))
              (when (and (not (string/has-suffix? "/" to)) (try (do (disk/list (string to "/")) true) ([_] false)))
                (set to (string to "/")))   # (a directory named without its slash)
              (when (string/has-suffix? "/" to) (set to (string to (last (string/split "/" from)))))
              (spit to (slurp from))
              (print "copied " from " to " to))]
    "delete" ["delete file" "delete a file or an empty directory"
              (fn [env args] (shell-need args 1 "delete file") (def p (shell-path env (args 0))) (disk/delete p) (print "deleted " p))]
    "rename" ["rename from to" "rename or move a file on its disk"
              (fn [env args] (shell-need args 2 "rename from to")
                (disk/rename (shell-path env (args 0)) (shell-path env (args 1))) (print "renamed"))]
    "makedir" ["makedir name" "make a directory"
               (fn [env args] (shell-need args 1 "makedir name") (def p (shell-path env (args 0))) (disk/mkdir p) (print "made " p))]
    "ed" ["ed file" "edit a file in Ed"
          (fn [env args] (shell-need args 1 "ed file") (edit (shell-path env (args 0))))]
    "run" ["run file" "run a Janet file as a process, in a window of its own"
           (fn [env args] (shell-need args 1 "run file") (def p (shell-path env (args 0)))
             (proc/start (last (string/split "/" p)) run-file p))]
    "format" ["format drive [label]" "erase a disk (asks first)"
              (fn [env args]
                (shell-need args 1 "format drive [label]")
                (def d (string/ascii-lower (string/trimr (args 0) ":")))
                (def drive (case d "a" :a "b" :b "ram" :ram (error (string "no drive " (args 0)))))
                (def answer (string/trim (getline (string "Erase everything on " (string/ascii-upper d) ":? Type yes: "))))
                (if (= answer "yes") (do (disk/format drive (get args 1)) (print "formatted " (string/ascii-upper d) ":"))
                  (print "not formatted")))]
    "help" ["help" "list these commands"
            (fn [env args]
              (print "Shell commands (anything else, and any line starting with \"(\", is Janet):")
              (each k (sort (keys shell-commands))
                (def [usage what] (get shell-commands k))
                (print (string/format "  %-22s %s" usage what)))
              (print "The manual: the Guide icon on the desk, or (guide).")
              (print "The current directory: " (or (env :cwd) "A:/") " (the commands' paths start there; Janet's own file")
              (print "functions, slurp and spit among them, take whole paths such as \"RAM:/notes.txt\")."))]})

# ---- crashed tasks and Probe, the debugger (rom/janet/probe.janet: it uses the scheduler's own tables)

(var- probe-env nil)
(set probe-call
  (fn [name & args]
    (unless probe-env
      (def env (make-env root-env-of-os))
      (run-source (ea/probe-source) "probe.janet" env)
      (set probe-env env))
    ((get-in probe-env [name :value]) ;args)))

(defn- frames "A task's calls, the innermost first, through the fibers it runs (a try is one)." [f]
  (try (mapcat debug/stack (reverse (debug/lineage f))) ([_] @[])))

(defn- on-disk? "Is a source name a file's, not the ROM's?" [s] (and s (string/find ":/" s)))

(set probe-closed (fn [w] (when probe-env (probe-call 'probe/closed w))))

(def- FAULT-ID 65001)
# A crashed task says so in a box over its program's window, whatever the program (Baughn 2026-12-23: machines too): one
# box a program, which counts what crashes behind it.
(set fault
  (fn [f err]
    (def w (window-of f))
    (def at (ea/where f))
    (def place (if at (string "\nat " (last (string/split "/" (at 0))) " line " (at 1)) ""))
    (def said (string err))
    (def spot (if at place said))
    (cond
      (get faults w) (put faults w (+ 1 (faults w)))
      # (the crash just ignored: it stays quiet a while, else one in a busy handler never let go of the window)
      (< (now) (get-in ignored [w spot] 0)) nil
      (do
        (put faults w 1)
        (array/push failed [f err w])
        (when (> (length failed) 10) (array/remove failed 0))
        (def shown (if (get win-sizes w) w 1))   # (a program that closed its window: over the Shell)
        (when (ui/minimized? shown) (ui/restore shown))
        (ui/front shown)
        (ui/ask shown (if (= w shown) FAULT-ID (+ FAULT-ID w)) "Program fault"
                (string "Task halted. Dynamo fault " (string/format "%08X" (band 0xFFFF (hash said))) place
                        "\n" (string/slice said 0 (min 60 (length said))))
                ["Probe" "Ignore"]
                (fn [i]
                  (def more (- (get faults w 1) 1))
                  (put faults w nil)
                  (when (> more 0) (eprint more " more crashed meanwhile"))
                  (if (= i 0) (probe-call 'probe/open f)
                    (do
                      (unless (get ignored w) (put ignored w @{}))
                      (put (ignored w) spot (+ (now) 10))
                      (when-let [k (find-index |(= f ($ 0)) failed)] (array/remove failed k)))))
                :fault)))))

(defn probe
  "Probe, the debugger: programs and their tasks, the source with the line a task stands at, its calls, and their
  variables. Click a line to set a breakpoint. What it opens on: a task, or nothing."
  [&opt task]
  (probe-call 'probe/open task))
(def inspect "Probe's older name." probe)

(def- startable ["A:/startup.janet" "B:/startup.janet" "A:/main.janet" "B:/main.janet"])

(defn- autorun [env]
  # a floppy's startup.janet gets a usual window; its main.janet is an industrial machine's program: one window
  # filling the screen, no frame and no desk (Baughn 1572601240842408048)
  (each p startable
    (when (disk/exists? p)
      (def name (last (string/split "/" p)))
      (buffer/push (env :out) (string "Running " p " (its own window)\n"))
      (proc-start name (if (= name "main.janet") [0 1 ui/screen-width (- ui/screen-height 1) name [:borderless :full]]) run-file p)
      # (a desk on the floppy: the Shell waits as an icon, and in the system menu)
      (when (= name "startup.janet") (ui/minimize 1))
      (break))))

(def- floppy-art   # (its shutter down, going into the slot; see insert-picture for the colours)
  ["bbbbbbbbbbbbb." "bbwwwwwwwwwbbb" "bbwggggggwwbbb" "bbwwwwwwwwwbbb" "bbwggggwwwwbbb" "bbwwwwwwwwwbbb"
   "bbbbbbbbbbbbbb" "bbbbbbbbbbbbbb" "bbbsssssssbbbb" "bbbssbbsssbbbb" "bbbssbbsssbbbb" "bbbsssssssbbbb"])

(defn- insert-picture "A floppy k dots on its way down into a drive's slot, 28 by 20 dots." [k]
  (def rows
    (seq [y :range [0 20]]
      (def art (if (< y 14) (get floppy-art (- y k))))
      (def [side middle]
        (cond (< y 13) ["......." ".............."]
              (= y 14) ["ggggggk" "kkkkkkkkkkkkkk"]
              ["ggggggg" "gggggggggggggg"]))
      (string side (or art middle) (if (= y 17) "gggalgg" (string/reverse side)))))
  (def letters {"b" "0" "w" "1" "g" "2" "s" "3" "k" "4" "a" "5" "l" "6" "." "."})
  {:w 28 :h 20 :palette ["#3f6aa0" "#e8e0c8" "#8a90a0" "#c8c8d0" "#14161a" "#5a6070" "#6aa040"]
   :data (string/join (map |(letters (string/from-bytes $)) (string/join rows)))})

(defn- drive-says "What to tell who put a disk in that doesn't start, or nil: the drive is empty." [drive]
  (if (disk/present? drive) "Nothing to start on that disk"
    (let [why (ea/disk-why)]
      (cond (string/find "no disk" why) nil
            (string/find "formatted" why) "That disk isn't formatted"
            "That disk can't be read"))))

(defn- insert-notice
  "With no readable disk in a drive at start-up: a small window over the Shell that asks for one, and starts it when it
  goes in. A line typed in it is the Shell's, and puts it away, as its button and close box do."
  [env]
  (ui/window NOTICE 23 6 34 11 "No disk" [:close :drag])
  (ui/image NOTICE 1 10 0 14 6 4090)
  (ui/text NOTICE 2 1 7 :white "      Insert a System disk")
  # (the window in front has the keyboard on every screen: who types here means the Shell)
  (ui/line NOTICE 4 0 8 :fill "> " (fn [text seq]
                                     (def shell (get ui-handlers [1 2]))
                                     (close-notice)
                                     (ui/focus 1)
                                     (shell text seq)))
  (ui/button NOTICE 3 10 10 14 "Use the Shell" (fn [] (close-notice) (ui/focus 1)))
  (put win-handlers NOTICE @{:close (fn [] (close-notice) (ui/focus 1))})
  (ui/focus NOTICE)   # (a screen open since before the restart has the Shell in its hands)
  (def me (spawn (fn []
                   (def me (fiber/current))
                   (each k [0 2 4 6]
                     (when (= notice me) (ui/pixmap 4090 (insert-picture k)) (sleep 0.3)))
                   (var stamps nil)
                   (while (= notice me)
                     (def seen [(disk/stamp :a) (disk/stamp :b)])   # (no disk access: the drives stay quiet)
                     (unless (= seen stamps)
                       (set stamps seen)
                       (if (some disk/exists? startable) (do (close-notice) (autorun env))
                         (let [says (or (drive-says :a) (drive-says :b) "Insert a System disk")]
                           (ui/text NOTICE 2 1 7 :white
                                    (string/format "%-32s" (string (string/repeat " " (div (- 32 (length says)) 2)) says))))))
                     (when (= notice me) (sleep 1))))))
  (put system me true)   # (Break leaves it alone)
  (set notice me))

(defn ea/start
  "Start the scheduler: the REPL tab, and a floppy's startup.janet (A: first, then B:) if there is one (the ROM does
  this at boot); with no disk in a drive, a window asks for one."
  []
  (ea/trim)   # (a quarter of a megabyte only a debugger of the ROM itself would read)
  (set root-env-of-os (curenv))
  (def env (make-env (curenv)))
  (set repl-env env)
  (put env :cwd "A:/")
  (ui/send 'screen ui/screen-width ui/screen-height)
  (ui/title "GCC Field Computer   Kernel ROM 1.4")
  (repl-tab env)
  (if (or (disk/present? :a) (disk/present? :b)) (autorun env) (insert-notice env))
  (run))
