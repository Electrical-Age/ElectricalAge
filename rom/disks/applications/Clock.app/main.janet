# Clock: the world's time in big digits, and alarms that write to the bus: at its time each day an alarm sets a colour
# channel or sends a value to a device (Baughn 2026-12-23). They ring while Clock is open, minimised or not, and are kept
# on its disk. A time players slept through rings when they wake.

(def t (proc/tab))
(def file (string ((curenv) :app-dir) "alarms.jdn"))
(var hours (ui/clock-hours))   # (Prefs may change it while Clock is open)
(def alarms @[])    # @{:at minutes after midnight, :to "red", "30" or "30/2", :value number, :on boolean}
(var chosen nil)    # an index in alarms
(var said ["" :light-gray])

# ---- times and targets

(def time-peg
  (peg/compile ~{:n (number (between 1 2 :d))
                 :main (* :n (+ (* ":" (number (2 :d))) (constant 0)) (any " ") (+ (* '(+ "am" "pm") -1) (* (constant nil) -1)))}))

(defn read-time "Minutes after midnight, from 6:30, 18:05, 7 or 7:15 pm; nil if it isn't a time." [s]
  (when-let [[h m half] (peg/match time-peg (string/ascii-lower (string/trim s)))]
    (when (and (< m 60) (if half (<= 1 h 12) (< h 24)))
      (+ m (* 60 (case half "am" (mod h 12) "pm" (+ 12 (mod h 12)) h))))))

(defn show-time [minutes]
  (def h (div minutes 60))
  (def m (mod minutes 60))
  (if (= hours 12) (string/format "%2d:%02d %s" (if (zero? (mod h 12)) 12 (mod h 12)) m (if (< h 12) "am" "pm"))
    (string/format "%02d:%02d" h m)))

(def colours (tabseq [name :in bus/colours] (string name) name))

(defn read-target "[:colour name], [:device address index], or nil." [s]
  (def s (string/ascii-lower (string/trim s)))
  (if-let [c (get colours s)] [:colour c]
    (let [parts (map scan-number (string/split "/" s))
          [a i] parts]
      (when (and (<= 1 (length parts) 2) a (= a (math/floor a)) (<= 17 a 255)
                 (or (= 1 (length parts)) (and i (= i (math/floor i)) (<= 0 i 255))))
        [:device a (or i 0)]))))

(defn colour? [a] (and a (= :colour (first (read-target (a :to))))))

(defn what "What an alarm does, in words." [a]
  (def [kind to index] (read-target (a :to)))
  (if (= kind :colour) (string/format "set %s to %g" (string to) (a :value))
    (string/format "write %g to address %d%s" (a :value) to (if (zero? index) "" (string ", index " index)))))

(defn good? "Is this a whole alarm? (the file may have been edited)" [a]
  (and (dictionary? a) (int? (a :at)) (<= 0 (a :at) 1439) (string? (a :to)) (read-target (a :to)) (number? (a :value))))

# ---- drawing

(def glyphs {"0" ["###" "# #" "# #" "# #" "###"] "1" ["  #" "  #" "  #" "  #" "  #"] "2" ["###" "  #" "###" "#  " "###"]
             "3" ["###" "  #" "###" "  #" "###"] "4" ["# #" "# #" "###" "  #" "  #"] "5" ["###" "#  " "###" "  #" "###"]
             "6" ["###" "#  " "###" "# #" "###"] "7" ["###" "  #" "  #" "  #" "  #"] "8" ["###" "# #" "###" "# #" "###"]
             "9" ["###" "# #" "###" "  #" "###"] ":" [" " "#" " " "#" " "] " " ["   " "   " "   " "   " "   "]})

(var face nil)
(defn draw-face []
  (def {:day day :hour h :minute m} (world-time))
  (def now-shown [day h m hours])
  (unless (= face now-shown)
    (set face now-shown)
    (def shown (show-time (+ m (* 60 h))))
    (def digits (map string/from-bytes (string/slice shown 0 5)))
    (for row 0 5
      (def dots (string/join (map |((glyphs $) row) digits) " "))
      (ui/text t (+ 10 row) 2 (+ 1 row) :lime
               (string/replace-all "#" "\u2588\u2588" (string/replace-all " " "  " dots))))
    (ui/text t 16 41 1 :light-gray (string/format "%-11s" (string "Day " day)))
    (ui/text t 17 41 5 :light-gray (if (= hours 12) (string/slice shown 6) "  "))))

(defn say [s &opt colour]
  (set said [s (or colour :light-gray)])
  (ui/text t 4 1 -1 (said 1) (string/slice s 0 (min 52 (length s)))))

(var draw nil)

(defn save "Write the alarms to the disk; if that fails, say why and return false." []
  (try (do (spit file (string/format "%j" (map table/to-struct alarms))) true)
    ([e] (say (string "Not saved: " (last (string/split ": " (string e)))) :red) false)))

(defn change "Change the chosen alarm by (f alarm), and keep it." [f]
  (def a (get alarms chosen))
  (if (nil? a) (say "Choose an alarm in the list, or press New" :yellow)
    (do (say "") (f a) (save) (draw))))

(set draw
  (fn []
    (ui/list t 3 1 8 [:fill 1] [:fill 5]
             (if (empty? alarms) ["No alarms yet: press New"]
               (map (fn [a] (string/format "%s %s  %s" (if (a :on) "on " "off") (show-time (a :at)) (what a))) alarms))
             (fn [i] (when (get alarms i) (set chosen i) (say "") (draw)))
             chosen)
    (ui/button t 22 8 -2 8 (case (get-in alarms [chosen :on]) true "Off" false "On" "On/Off") (fn [] (change |(put $ :on (not ($ :on))))))))

# ---- ringing

(defn ring [a]
  (def [kind to index] (read-target (a :to)))
  (if-not ((bus/address) 1) (say (string (show-time (a :at)) " came, but this computer isn't on a bus") :red)
    (try
      (do
        (if (= kind :colour) (bus/set to (a :value)) (bus/send to :write index (a :value)))
        (say (string (show-time (a :at)) " rang: " (what a)) :lime))
      ([e] (say (string (show-time (a :at)) " failed: " e) :red)))))

(defn due "The alarms whose times came after tick from and up to tick to, in order; each once, however long that is." [from to]
  (def out @[])
  (eachp [i a] alarms
    (def at (- (div (+ (* 1000 (a :at)) 59) 60) 6000))   # its tick on the first day
    (def last-one (+ at (* 24000 (math/floor (/ (- to at) 24000)))))
    (when (and (a :on) (> last-one from)) (array/push out [last-one i a])))
  (map last (sort out)))   # (at the same minute, as they stand in the list)

# ---- the window

(defn entry "A line that changes one thing of the chosen alarm." [id x w prompt parse key wrong]
  (ui/line t id x -4 w prompt
           (fn [text seq]
             (def v (parse text))
             (if (nil? v) (say wrong :red)
               (change (fn [a]
                         (put a key v)
                         (when (colour? a) (put a :value (max 0 (min 1 (a :value))))))))   # (a new target may be one)
             (ui/busy t id seq false))))

(defn new-alarm []
  (if (>= (length alarms) 20) (say "Clock keeps at most 20 alarms" :red)
    (do
      (array/push alarms @{:at 360 :to "red" :value 1 :on false})
      (set chosen (- (length alarms) 1))
      (when (save) (say "Edit below, press Enter after each, then press On"))
      (draw))))

(defn delete []
  (change (fn [_] (array/remove alarms chosen) (set chosen nil))))

(ui/place t 7 2 54 19)
(ui/clear t)
(ui/text t 2 1 7 :yellow "Alarms, every day")
(entry 5 1 16 "Time: " read-time :at "A time is like 6:30, 18:05 or 7:15 pm")
(entry 6 18 20 "Target: " (fn [s] (when (read-target s) (string/ascii-lower (string/trim s)))) :to
       "A target is a colour (red) or an address (30, 30/2)")
(entry 7 39 14 "Value: " (fn [s]
                          (def v (scan-number (string/trim s)))
                          (if (and v (if (colour? (get alarms chosen)) (<= 0 v 1) (< (math/abs v) 1e30))) v)) :value
       "A value is a number (0 to 1 for a colour)")
(ui/button t 21 1 -2 6 "New" new-alarm)
(ui/button t 23 17 -2 10 "Ring now" (fn [] (if-let [a (get alarms chosen)] (ring a) (change nil))))
(ui/button t 24 28 -2 9 "Delete" delete)
(ui/menus t [["Clock" ["New alarm" "n"] ["Ring now" "r"] ["Delete" ""] nil ["Close" "q"]]]
          (fn [menu item]
            (case item
              "New alarm" (new-alarm)
              "Ring now" (if-let [a (get alarms chosen)] (ring a) (change nil))
              "Delete" (delete)
              "Close" (proc/close t))))
(when (disk/exists? file)
  (def text (try (slurp file) ([_] nil)))
  (def kept (if text (try (parse text) ([_] nil))))
  (def good (if (indexed? kept) (filter good? kept) []))
  (array/concat alarms (map |(merge $ {}) good))
  (when (or (not (indexed? kept)) (< (length good) (length kept)))
    # (the next change writes the file anew: a copy first)
    (say (if (and text (try (do (spit (string ((curenv) :app-dir) "alarms.old") text) true) ([_] false)))
           "Skipped unreadable alarms: they are in alarms.old"
           "Skipped unreadable alarms; no copy could be kept") :red)))
(draw)
(draw-face)
(ui/focus t)

(var before (ea/world-time))
(forever
  (sleep 0.25)
  (unless (= hours (ui/clock-hours))
    (set hours (ui/clock-hours))
    (draw))
  (draw-face)
  (def at (ea/world-time))
  (each a (due before at) (ring a))   # (set back by an operator: none are due until their next time)
  (set before at))
