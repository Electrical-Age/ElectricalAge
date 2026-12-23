# Probe, Dynamo's debugger (Baughn 2026-12-23). In the ROM, but compiled only when it is first opened, in the stdlib's own
# environment: it reads the scheduler's tables (procs, tasks, paused, stepping, breaks, failed).
#
# Left, the programs and their tasks. Right, the source of the chosen task's call with the line it stands at, and under
# it the calls and the call's variables. Breakpoints are Janet's, set at the start of a line in every function compiled
# from that file. A step sets one on every line of every program for as long as that task runs, and takes them away
# before any other task does.

(def LINES 160)       # source lines sent at most
(def ABOVE 4)         # lines shown over the current one, if there is room
(def STOPS 200)       # lines a step passes at most before the other tasks get their turn

(var win nil)         # Probe's window, while it is open
(var chosen nil)      # what is shown: [:task f] or [:program window]
(var call-at 0)       # the call shown, 0 the innermost
(var path @[])        # values gone into, from the call's variables: [label value] each
(var picked false)    # the player picked that call; else it is the innermost on a disk
(var stood nil)       # where the chosen task stood when last shown
(var note nil)        # said instead of the task's state, until something else is chosen
(var src-at nil)      # the [file line height] whose source is shown,
(var src-top 1)       # its first line sent,
(var src-text nil)    # and its lines, [number text]
(var src-id 100)      # the list's element: a new one starts at its top on every screen
(def sent @{})        # element -> what it shows, to send only what changed
(def acts @{})        # element -> what its rows stand for

# ---- values in a line

(defn short "A value in a few characters, never walking a big structure (Argon's review)." [v]
  (def s (case (type v)
           :table (string "@{...} " (length v) " keys")
           :struct (string "{...} " (length v) " keys")
           :array (string "@[...] " (length v))
           :tuple (string "[...] " (length v))
           :buffer (string "@" (string/format "%j" (string/slice v 0 (min 30 (length v)))))
           :string (string/format "%j" (string/slice v 0 (min 30 (length v))))
           :function (string "<function " (or (disasm v :name) "?") ">")
           :cfunction "<cfunction>"
           :fiber (string "<task " (fiber/status v) ">")
           (describe v)))   # (%j refuses what isn't data: a parser, a file, nan)
  (if (> (length s) 48) (string (string/slice s 0 45) "...") s))

(defn inside "What is in a value: [label value] rows, 200 at most." [v]
  (def rows @[])
  (var k (next v))
  (while (and (not (nil? k)) (< (length rows) 200))
    (array/push rows [(short k) (get v k)])
    (set k (next v k)))
  (if (dictionary? v) (sort-by first rows) rows))

(defn base [file] (last (string/split "/" file)))

# ---- running a task a step at a time (the scheduler's: probe/run stands in for ea/run)

(defn ends? "Whether a step begun at st's place ends at a breakpoint reached at place." [{:how how :from from} place]
  (def [_ line depth owner body] place)
  (def [_ line0 depth0 owner0 body0] (or from [nil 0 0]))
  (def same (and (= depth depth0) (= owner owner0)))   # the call it began in, not one that took its place
  (cond (nil? from) true
        (= how :out) (< depth depth0)
        (and same (= line line0) (not= body body0)) false   # (a try's body, on the try's own line)
        (= how :over) (or same (< depth depth0))
        true))

(defn probe/run "Run task f to where its step ends, or its turn does." [f v]
  (def st (get stepping f))
  (ea/line-breaks nil nil true)
  (var r (ea/run f v))
  (var n 0)
  (var there false)
  (while (= :debug (fiber/status f))
    (def place (ea/where f))
    (set there (or (nil? place) (get-in breaks [(place 0) (place 1)]) (ends? st place)))
    (when (or there (>= (++ n) STOPS)) (break))
    (set r (ea/run f nil)))
  (ea/line-breaks nil nil false)
  (eachp [file lines] breaks (ea/line-breaks file (keys lines) true))
  (when there (put stepping f nil))
  r)

# ---- what the lists show

(defn failure [f] (find |(= f ($ 0)) failed))

(defn task-row [f]
  (def at (ea/where f))
  (string " " (cond
                (failure f) "crashed"
                (get paused f) "stopped"
                (get stepping f) "stepping"
                "waiting")
          (if at (string " line " (at 1)) "")))

(defn all-tasks "[text what] rows: each program, its tasks under it." []
  (def rows @[])
  (def of @{})   # window -> its tasks
  (defn add [w f] (put of w (array/push (get of w @[]) f)))
  (each [f _ w] failed (add w f))
  (each f (keys tasks) (unless (get system f) (add (window-of f) f)))
  (each w (sort (array/concat @[1] (keys procs)))
    (unless (= w win)
      (array/push rows [(if (= w 1) "Shell" (get-in procs [w :name])) [:program w]])
      (each f (get of w []) (array/push rows [(task-row f) [:task f]]))))
  rows)

(defn program-file "The disk file a program was made from, as far as it shows." [w]
  (def env (or (proc-env-of w) @{}))
  (or (env :program)
      (some (fn [f] (when (env-of? f env) (get (ea/where f) 0))) (keys tasks))
      (some |(when (table? $) (when-let [m ($ :source-map)] (when (on-disk? (m 0)) (m 0)))) (values env))))

(defn calls "The chosen task's calls, as far out as its program's own (all, if none is a disk's)." []
  (def cs (if (and chosen (= :task (chosen 0))) (frames (chosen 1)) []))
  (def own (filter |(on-disk? ((cs $) :source)) (range (length cs))))
  (if (empty? own) cs (array/slice cs 0 (+ 1 (last own)))))

(defn variables "[label value] rows for the lower right list." []
  (cond
    (not (empty? path)) (inside ((last path) 1))
    (nil? chosen) []
    (= :program (chosen 0))
    (let [env (proc-env-of (chosen 1))]
      (if env (seq [k :in (sort (filter symbol? (keys env)))] (let [e (env k)] [(string k) (if-let [r (get e :ref)] (r 0) (get e :value))])) []))
    (let [ls (or (get-in (calls) [call-at :locals]) {})]
      (seq [k :in (sort (keys ls)) :unless (string/has-prefix? "_0" k)] [(string k) (ls k)]))))

(defn read-lines "Lines [from, to) of a file, as [number text], reading no more of it than that." [file from n]
  (def out @[])
  (with [f (file/open file :r)]
    (var i 0)
    (while (< i (+ from n -1))
      (def l (file/read f :line))
      (unless l (break))
      (++ i)
      (when (>= i from) (array/push out [i (string/trimr l)]))))
  out)

# ---- drawing

(defn put-list [id x y w h rows on-row &opt mark]
  (def items (map first rows))
  (put acts id (map |(get $ 1) rows))
  (def now-shown [items mark x y w h])
  (unless (deep= now-shown (get sent id))
    (put sent id now-shown)
    (ui/list win id x y w h items (fn [i] (def what (get-in acts [id i])) (unless (nil? what) (on-row what))) mark)))

(defn put-text [id x y colour s]
  (unless (deep= [colour s x y] (get sent id))
    (put sent id [colour s x y])
    (ui/text win id x y colour s)))

(var refresh nil)

(defn choose [what]
  (set chosen what)
  (array/clear path)
  (set picked false)
  (set stood nil)
  (set note nil)
  (set src-at nil)
  (refresh))

(defn follow "The call to show: the one picked, until the task moves; else its innermost on a disk." [cs]
  (def at (if (and chosen (= :task (chosen 0))) (ea/where (chosen 1))))
  (unless (= at stood)
    (set stood at)
    (set picked false)
    (array/clear path))
  (unless (and picked (< call-at (length cs)))
    (set call-at (or (find-index |(on-disk? ($ :source)) cs) 0))))

(defn current "The [file line] of the call shown; the line nil for a program." []
  (when chosen
    (if (= :program (chosen 0))
      [(program-file (chosen 1)) nil]
      (let [fr (get (calls) call-at)] [(get fr :source) (get fr :source-line)]))))

(defn set-break "Set a breakpoint on a line, or the next that has code; take it away if there is one." [file line]
  (def lines (or (get breaks file) @{}))
  (put breaks file lines)
  (if (get lines line)
    (do (put lines line nil) (ea/line-breaks file [line] false))
    (let [at (find |(pos? (ea/line-breaks file [$] true)) (range line (+ line 12)))]
      (put lines (or at line) true)))
  (when (empty? lines) (put breaks file nil))
  (refresh))

(defn load-lines "Show file from line top on; a new list, so that it starts at its top on every screen." [file top]
  (set src-top (max 1 top))
  (set src-text (if (on-disk? file) (try (read-lines file src-top LINES) ([_] nil))))
  (ui/remove win src-id)
  (set src-id (if (= src-id 100) 101 100))
  (put sent src-id nil))

(defn show-source [h]
  (def at (or (current) [nil nil]))
  (def [file line] at)
  (def there (on-disk? file))
  (unless (= [file line h] src-at)   # (only then: the player may have paged on)
    (set src-at [file line h])
    (load-lines file (if line (- line (max 0 (min ABOVE (- (div h 2) 1)))) 1)))
  (put-text 10 23 2 :yellow
            (string/format "%-52s" (cond there file file "In the ROM: no source to show" "")))
  (def lines (get breaks file {}))
  (def rows
    (if src-text
      (array/concat
        (if (> src-top 1) @[["      ... earlier lines" [:page (- src-top LINES)]]] @[])
        (map (fn [[n s]] [(string/format "%s%s%4d %s" (if (get lines n) "*" " ") (if (= n line) ">" " ") n s) [:line n]]) src-text)
        (if (= LINES (length src-text)) @[["      ... later lines" [:page (+ src-top LINES)]]] @[]))
      (if there @[[(string "Can't read " (base file) ": is its disk in?") nil]] @[])))
  (put-list src-id 23 3 :fill h rows
            (fn [[what n]] (if (= what :line) (set-break file n) (do (load-lines file n) (refresh))))
            (if line (find-index |(= [:line line] ($ 1)) rows))))

(defn show-state []
  (def f (if (and chosen (= :task (chosen 0))) (chosen 1)))
  (def bad (if f (failure f)))
  (def at (if f (ea/where f)))
  (def place (if at (string " at " (base (at 0)) " line " (at 1)) ""))
  (def said (cond
              note note
              bad (string "Crash" (if at (string " at " (base (at 0)) ":" (at 1)) "") ": " (bad 1))
              (nil? f) "Choose a task to step it, or click a line to set a breakpoint"
              (get paused f) (string "Stopped" place)
              (get stepping f) (case ((stepping f) :how)
                                 :out "Running until this call is done"
                                 :over "Running to the next line, skipping over calls"
                                 "Running to the next line")
              (get tasks f) (string "Waiting" place)
              "This task has ended"))
  (put-text 9 0 1 (cond bad :red (and f (get paused f)) :lime :light-gray)
            (string/slice said 0 (min (length said) (max 0 ((ui/size win) 0))))))

(set refresh
  (fn []
    (when (and win (get procs win))
      (when (and chosen (= :program (chosen 0)) (nil? (proc-env-of (chosen 1)))) (set chosen [:program 1]))
      (def rows (all-tasks))
      (put-list 20 0 2 22 :fill rows choose (find-index |(= chosen ($ 1)) rows))
      (def cs (calls))
      (follow cs)
      (show-state)
      # (the source gets the larger part of the height, and the calls and variables always some)
      (def h (max 3 (math/floor (* 0.6 (- ((ui/size win) 1) 4)))))
      (show-source h)
      (put-text 11 23 (+ h 3) :yellow "Calls")
      (put-list 21 23 (+ h 4) 20 :fill
                (seq [[i fr] :pairs cs]
                  [(string (case (fr :name) nil "(program)" "thunk" "(program)" (fr :name)) " " (or (fr :source-line) "")) i])
                (fn [i] (set call-at i) (set picked true) (array/clear path) (refresh))
                (if (empty? cs) nil call-at))
      (def label (cond (not (empty? path)) (string/join (map first path) " > ")
                       (and chosen (= :program (chosen 0))) "Definitions"
                       "Variables"))
      (put-text 12 44 (+ h 3) :yellow (string/format "%-32s" (string/slice label 0 (min 32 (length label)))))
      (def vars (map (fn [[k v]] [(string k " = " (short v)) [k v]]) (variables)))
      (put-list 22 44 (+ h 4) :fill :fill (if (empty? path) vars (array/concat @[[".. back" :back]] vars))
                (fn [what]
                  (cond (= what :back) (array/pop path)
                        (index-of (type (what 1)) [:table :struct :array :tuple]) (array/push path what))
                  (refresh))))))

# ---- the buttons

(defn go "Step, or with how nil continue." [how]
  (def f (if (and chosen (= :task (chosen 0))) (chosen 1)))
  (set note (cond (nil? f) "Choose a task first"
                  (failure f) "This task crashed, so it can't go on"
                  (nil? (get tasks f)) "This task has ended"))
  (unless note
    (put stepping f (if how {:how how :from (ea/where f)}))
    (when (get paused f)
      (put paused f nil)
      (array/push ready [f nil])))
  (refresh))

(defn clear-breaks []
  (eachk file breaks (ea/line-breaks file nil false))
  (table/clear breaks))

(defn probe/closed "Window w goes: if it is Probe's, its breakpoints go too, and what it stopped runs on." [w]
  (when (= w win)
    (set win nil)
    (clear-breaks)
    (table/clear stepping)
    (each f (keys paused) (put paused f nil) (array/push ready [f nil]))))

(defn shell-here []
  (def w (cond (nil? chosen) 1 (= :program (chosen 0)) (chosen 1) (window-of (chosen 1))))
  (def name (string "Shell in " (if (= w 1) "Shell" (get-in procs [w :name]))))
  (def t (proc/new-tab name))
  # (an environment made from the program's: it knows its names, and what the program prints stays where it was)
  (def env (make-env (proc-env-of w)))
  (put (get procs t) :env env)
  (repl-tab env t name)
  (ui/focus t))

(defn build []
  (table/clear sent)
  (ui/button win 1 0 0 6 "Step" (fn [] (go :into)))
  (ui/button win 2 7 0 6 "Over" (fn [] (go :over)))
  (ui/button win 3 14 0 5 "Out" (fn [] (go :out)))
  (ui/button win 4 20 0 10 "Continue" (fn [] (go nil)))
  (ui/menus win [["Probe" ["Step" "s"] ["Step over" "o"] ["Step out" "u"] ["Continue" "c"] nil
                  ["Shell here" ""] ["Clear breakpoints" ""] nil ["Close" "q"]]]
            (fn [menu item]
              (case item
                "Step" (go :into)
                "Step over" (go :over)
                "Step out" (go :out)
                "Continue" (go nil)
                "Shell here" (shell-here)
                "Clear breakpoints" (do (clear-breaks) (refresh))
                "Close" (proc/close win))))
  (ui/on-move win (fn [cw ch] (refresh))))

(var refreshed nil)   # the window kept up to date,
(var refresher nil)   # and the task that keeps the window up to date: tasks come, go and move on by themselves
(defn keep-fresh []
  (unless (and (= win refreshed) (get tasks refresher))
    (set refreshed win)
    (def me win)
    (set refresher (spawn (fn [] (while (= win me) (refresh) (sleep 0.5)))))
    (put system refresher true)))   # (Break leaves it alone)

(defn probe/open "Open Probe, or bring it forward, on task f (or as it was)." [f]
  (def fresh (not (and win (get procs win))))
  (when fresh (set win (proc/new-tab "Probe" [2 2 76 21 "Probe"])))
  # (whoever asked, what follows is Probe's: its buttons' tasks run in the environment they were made in)
  (def me (fiber/current))
  (def was (fiber/getenv me))
  (fiber/setenv me (proc/env win))
  (defer (fiber/setenv me was)
    (when fresh (build))
    (keep-fresh)
    (ui/restore win)
    (ui/focus win)
    (cond f (choose [:task f])
          (nil? chosen) (choose [:program 1])
          (refresh)))
  win)
