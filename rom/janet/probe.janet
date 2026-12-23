# Probe, Dynamo's debugger (Baughn 2026-12-23). In the ROM, but compiled only when it is first opened, in the stdlib's own
# environment: it reads the scheduler's tables (procs, tasks, paused, stepping, breaks, failed).
#
# Left, the programs and their tasks. Right, the source of the chosen task's call with the line it stands at, and under
# it the calls and the call's variables. Breakpoints are Janet's, set at the start of a line in every function compiled
# from that file. A step sets one on every line of every program for as long as that task runs, and takes them away
# before any other task does.

(def LINES 160)       # source lines sent at most
(def ABOVE 4)         # lines shown over the current one
(def STOPS 200)       # lines a step passes at most before the other tasks get their turn
(def SRC-H 11)

(var win nil)         # Probe's window, while it is open
(var chosen nil)      # what is shown: [:task f] or [:program window]
(var call-at 0)       # the call shown, 0 the innermost
(var path @[])        # values gone into, from the call's variables: [label value] each
(var src-file nil)    # the source shown,
(var src-top 1)       # its first line sent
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
           (string/format "%j" v)))
  (if (> (length s) 48) (string (string/slice s 0 45) "...") s))

(defn inside "What is in a value: [label value] rows." [v]
  (case (type v)
    :table (seq [k :in (take 200 (sort-by short (keys v)))] [(short k) (get v k)])
    :struct (seq [k :in (take 200 (sort-by short (keys v)))] [(short k) (get v k)])
    :array (seq [i :range [0 (min 200 (length v))]] [(string i) (v i)])
    :tuple (seq [i :range [0 (min 200 (length v))]] [(string i) (v i)])
    []))

(defn base [file] (last (string/split "/" file)))

# ---- running a task a step at a time (the scheduler's: probe/run stands in for ea/run)

(defn probe/run "Run task f to where its step ends, or its turn does." [f v]
  (def {:how how :depth from} (get stepping f))
  (ea/line-breaks nil nil true)
  (var r (ea/run f v))
  (var n 0)
  (var there false)
  (while (= :debug (fiber/status f))
    (def [file line depth] (or (ea/where f) [nil 0 0]))
    (set there (or (get-in breaks [file line])
                   (case how :into true :over (<= depth from) :out (< depth from))))
    (when (or there (>= (++ n) STOPS)) (break))
    (set r (ea/run f nil)))
  (ea/line-breaks nil nil false)
  (eachp [file lines] breaks (ea/line-breaks file (keys lines) true))
  (when there (put stepping f nil))
  r)

# ---- what the lists show

(defn failure [f] (find |(= f ($ 0)) failed))

(defn standing "Where a task stands on a disk's source: its first call there, or nil." [f]
  (find |(on-disk? ($ :source)) (frames f)))

(defn task-row [f]
  (def at (standing f))
  (string " " (cond
                (failure f) "crashed"
                (get paused f) "stopped"
                (get stepping f) "stepping"
                "waiting")
          (if at (string " line " (at :source-line)) "")))

(defn all-tasks "[text what] rows: each program, its tasks under it." []
  (def rows @[])
  (def shown @[])
  (each w (sort (array/concat @[1] (keys procs)))
    (def env (proc-env-of w))
    (unless (= w win)
      (array/push rows [(if (= w 1) "Shell" (get-in procs [w :name])) [:program w]])
      (each f (array/concat (filter |(= w (window-of ($ 0))) failed) (keys tasks))
        (def f (if (indexed? f) (f 0) f))
        (when (and (env-of? f env) (not (get system f)))
          (array/push rows [(task-row f) [:task f]])))))
  rows)

(defn program-file "The disk file a program was made from, as far as it shows." [w]
  (or (when-let [a (get-in procs [w :app])] (string a "main.janet"))
      (some (fn [f] (when (env-of? f (proc-env-of w)) (get (standing f) :source))) (keys tasks))
      (some |(when (table? $) (when-let [m ($ :source-map)] (when (on-disk? (m 0)) (m 0)))) (values (proc-env-of w)))))

(defn calls "The chosen task's calls." []
  (if (and chosen (= :task (chosen 0))) (frames (chosen 1)) []))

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
  (def now-shown [items mark])
  (unless (deep= now-shown (get sent id))
    (put sent id now-shown)
    (ui/list win id x y w h items (fn [i] (def what (get-in acts [id i])) (unless (nil? what) (on-row what))) mark)))

(defn put-text [id x y colour s]
  (unless (deep= [colour s] (get sent id))
    (put sent id [colour s])
    (ui/text win id x y colour s)))

(var refresh nil)

(defn choose [what]
  (set chosen what)
  (array/clear path)
  (set call-at 0)
  (when (= :task (what 0))
    (set call-at (or (find-index |(on-disk? ($ :source)) (frames (what 1))) 0)))
  (set src-file nil)
  (refresh))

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

(defn show-source []
  (def [file line] (or (current) [nil nil]))
  (def there (on-disk? file))
  (def moved (or (not= file src-file) (and line (not (<= src-top line (+ src-top LINES -1))))))
  (when (or moved (not (deep= line (get sent :line))))
    (when line (set src-top (max 1 (- line ABOVE))))
    (when (and moved (not line)) (set src-top 1))
    (set src-file file)
    (put sent :line line)
    (put sent src-id nil)
    (ui/remove win src-id)
    (set src-id (if (= src-id 100) 101 100))
    (put sent src-id nil)
    (put sent :text (if there (try (read-lines file src-top LINES) ([_] nil)))))
  (def text (get sent :text))
  (put-text 10 23 1 :yellow
            (string/format "%-52s" (cond there file file "In the ROM: no source to show" "")))
  (def lines (get breaks file {}))
  (def rows
    (if text
      (array/concat
        (if (> src-top 1) @[["      ... earlier lines" [:page (max 1 (- src-top LINES))]]] @[])
        (map (fn [[n s]] [(string/format "%s%s%4d %s" (if (get lines n) "*" " ") (if (= n line) ">" " ") n s) [:line n]]) text)
        (if (= LINES (length text)) @[["      ... later lines" [:page (+ src-top LINES)]]] @[]))
      (if there @[[(string "Can't read " (base file) ": is its disk in?") nil]] @[])))
  (put-list src-id 23 2 :fill SRC-H rows
            (fn [[what n]]
              (if (= what :line) (set-break file n)
                (do
                  (set src-top n)
                  (put sent :text (try (read-lines file n LINES) ([_] nil)))
                  (refresh))))
            (if line (find-index |(= [:line line] ($ 1)) rows))))

(defn show-state []
  (def f (if (and chosen (= :task (chosen 0))) (chosen 1)))
  (def bad (if f (failure f)))
  (def at (if f (standing f)))
  (def place (if at (string " at " (base (at :source)) " line " (at :source-line)) ""))
  (def said (cond
              bad (string "Crashed" place ": " (bad 1))
              (nil? f) "Choose a task, or click a line for a breakpoint"
              (get paused f) (string "Stopped" place)
              (get stepping f) (string "Stops at the next line it runs")
              (get tasks f) (string "Waiting" place)
              "This task has ended"))
  (put-text 9 34 0 (cond bad :red (and f (get paused f)) :lime :light-gray)
            (string/slice said 0 (min (length said) (max 0 (- ((ui/size win) 0) 34))))))

(set refresh
  (fn []
    (when (and win (get procs win))
      (def rows (all-tasks))
      (put-list 20 0 1 22 :fill rows choose (find-index |(= chosen ($ 1)) rows))
      (show-state)
      (show-source)
      (def cs (calls))
      (put-text 11 23 13 :yellow "Calls")
      (put-list 21 23 14 20 :fill
                (seq [[i fr] :pairs cs] [(string (or (fr :name) "(program)") " " (or (fr :source-line) "")) i])
                (fn [i] (set call-at i) (array/clear path) (set src-file nil) (refresh))
                (if (empty? cs) nil call-at))
      (put-text 12 44 13 :yellow (string/format "%-32s" (if (empty? path) (if (and chosen (= :program (chosen 0))) "Definitions" "Variables")
                                                         (string/slice (string/join (map first path) " > ") 0 (min 32 (length (string/join (map first path) " > ")))))))
      (def vars (map (fn [[k v]] [(string k " = " (short v)) [k v]]) (variables)))
      (put-list 22 44 14 :fill :fill (if (empty? path) vars (array/concat @[[".. back" :back]] vars))
                (fn [what]
                  (cond (= what :back) (array/pop path)
                        (index-of (type (what 1)) [:table :struct :array :tuple]) (array/push path what))
                  (refresh))))))

# ---- the buttons

(defn go [how]
  (def f (if (and chosen (= :task (chosen 0))) (chosen 1)))
  (when (and f (get tasks f))
    (def at (ea/where f))
    (when how (put stepping f {:how how :depth (if at (at 2) 0)}))
    (when (get paused f)
      (put paused f nil)
      (array/push ready [f nil])))
  (array/clear path)
  (refresh))

(defn clear-breaks []
  (eachk file breaks (ea/line-breaks file nil false))
  (table/clear breaks)
  (refresh))

(defn leave "Close Probe: its breakpoints go, and what it stopped runs on." []
  (clear-breaks)
  (table/clear stepping)
  (each f (keys paused) (put paused f nil) (array/push ready [f nil]))
  (def w win)
  (set win nil)
  (proc/close w))

(defn shell-here []
  (def w (cond (nil? chosen) 1 (= :program (chosen 0)) (chosen 1) (window-of (chosen 1))))
  (def name (string "Shell in " (if (= w 1) "Shell" (get-in procs [w :name]))))
  (def t (proc/new-tab name))
  (repl-tab (proc-env-of w) t name)
  (ui/focus t))

(defn open []
  (set win (proc/new-tab "Probe" [2 2 76 21 "Probe"]))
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
                "Clear breakpoints" (clear-breaks)
                "Close" (leave))))
  (ui/on-close win leave)
  (ui/on-move win (fn [cw ch] (refresh)))
  # (tasks come, go and move on by themselves)
  (def me win)
  (spawn-in (proc/env win) (fn [] (while (= win me) (refresh) (sleep 0.5)))))

(defn probe/open "Open Probe, or bring it forward, on task f (or as it was)." [f]
  (unless (and win (get procs win)) (open))
  (ui/restore win)
  (ui/focus win)
  (cond f (choose [:task f])
        (nil? chosen) (choose [:program 1])
        (refresh))
  win)
