# Tutorial: the mouse, the windows and the menu bar, by doing (Baughn 2026-11-19: a tutorial, as Windows had). A lesson
# says what to try and sees when it is done: a press, a move, a size, minimised and back, a pick, a second window
# brought forward and closed. Skip and Back go on and back at any time.

(def t (proc/tab))
(def W 58)
(def H 15)
(def least [50 13])        # a window sized smaller than this hides the lesson: it goes back to W by H
(var at 0)                 # the lesson shown,
(var doing nil)            # its :name,
(var since 0)              # when it was opened,
(var done false)           # and whether it has been done
(var size [W H])           # the window's size, to tell a move from a sizing
(var lamp :gray)
(var practice nil)         # the second window, while there is one
(var draw nil)

(defn wrap "s in lines of at most w characters." [s w]
  (def lines @[])
  (var line "")
  (each word (string/split " " s)
    (def longer (if (empty? line) word (string line " " word)))
    (if (<= (length longer) w)
      (set line longer)
      (do (array/push lines line) (set line word))))
  (array/push lines line)
  lines)

(defn finished "The lesson shown is done, if it is the one called name." [name]
  (when (and (not done) (= name doing))
    (set done true)
    (draw)))

# ---- the second window

(defn close-practice []
  (when practice
    (proc/close practice)
    (set practice nil)))

(defn open-practice "The second window, at (x, y), saying lines; a click in it calls (on-click)."
  [x y cw ch lines on-click]
  (close-practice)
  (def p (proc/new-tab "Practice" [x y cw ch "Practice" [:close :depth :drag]]))
  (set practice p)
  (ui/raw p 1 0 0 :fill :fill (fn [k mods]) (fn [x y] (on-click)))
  (eachp [i s] lines (ui/text p (+ 2 i) 1 (+ 1 i) :white s))
  (ui/on-close p (fn []
                   (close-practice)
                   (finished :front)      # (closed a lesson early)
                   (finished :close))))

(defn beside "The second window, partly behind this one: what it says shows once it is in front." [lines]
  (ui/place t 6 3 W H)
  (set size [W H])
  (draw)
  (open-practice 42 13 32 8 lines (fn [] (finished :front)))
  (ui/focus t))

(defn watch-icon "Wait for this window to be minimised and brought back, with a note on the desk meanwhile." []
  (def lesson at)
  (def here? (fn [] (and (= at lesson) (not done))))
  (spawn (fn []
           (while (and (here?) (not (ui/minimized? t))) (sleep 0.2))
           (when (here?)
             (open-practice 20 8 40 5 ["Tutorial is now an icon at the bottom"
                                    "of the desk. Double-click it (two"
                                    "quick clicks) to bring it back."] (fn []))
             (while (ui/minimized? t) (sleep 0.2))
             (close-practice)
             (finished :icon)))))

# ---- the lessons: :text says what to do, :praise what was learned; (:start) runs as the lesson opens

(def lessons
  [{:name :click :title "Pointing and clicking"
    :text "Welcome to Dynamo. You work it with the mouse: point at something and press the left button. Point at the button below that says Click me, then press and let go."
    :praise "That was a click. A button acts when you let go; move off it before you let go, and nothing happens. Click Next below to go on."}
   {:name :move :title "Moving a window"
    :text "This is a window. The strip along its top is the title bar. Point at the title, hold the left button down, move the mouse, and let go where you want the window."
    :praise "That is dragging. An outline shows where the window will land."}
   {:name :size :title "Sizing a window"
    :text "The bottom right corner of the window has a small handle. Drag it to make the window larger or smaller. If you make it too small, it springs back."
    :praise "Programs adjust to fit the new size. Not every window can be sized; one that can has the handle."}
   {:name :icon :title "Putting a window away" :start watch-icon
    :text "At the right end of the title bar are two boxes. Click the one with the low bar in it. The window becomes an icon at the bottom of the desk (the background): double-click it (two quick clicks) to bring it back."
    :praise "Icons open with a double-click: this one, and every program and drive on the desk. A minimised window's program keeps running."}
   {:name :menu :title "The menu bar"
    :text "The top row of the screen is the menu bar. It shows the menus of the window you clicked last. Click Lamp up there, then click a colour to light the lamp below."
    :praise "Click outside a menu, or press Esc, to close it. A letter beside an item is its shortcut: hold Alt and press R for red."}
   {:name :front :title "Windows behind windows" :start (fn [] (beside ["This is the practice window." "It is now in front."]))
    :text "A second window has opened, partly behind this one. Click inside it to bring it to the front."
    :praise "The window you clicked last gets the keyboard and the menu bar. The box at the far right of a title bar sends its window to the back."}
   {:name :close :title "Closing a window"
    :start (fn [] (beside ["This is the practice window." "Click the box at the top left," "in its title bar, to close it."]))
    :text "Click the practice window to bring it forward, then click the box at the left end of its title bar to close it."
    :praise "Closing a window usually ends its program. Save your work first: unsaved changes in Ed are lost if you close it this way."}
   {:name :end :title "That's all"
    :text "You can now find your way around Dynamo. The manual covers the rest: the Shell, the editor, the disks, and writing programs of your own. Click Open manual below to read it, or close this window when you are done."}])

(def last-lesson (dec (length lessons)))

(defn go [i]
  (set at (max 0 (min last-lesson i)))
  (set since (now))
  (set done false)
  (set doing ((lessons at) :name))
  (close-practice)
  (draw)
  (when-let [start ((lessons at) :start)] (start)))

(set draw
  (fn []
    (def lesson (lessons at))
    (def w (- (get size 0) 2))
    (ui/clear t)
    (ui/text t 1 1 0 :yellow (lesson :title))
    (when (< at last-lesson)
      (def count (string "Lesson " (+ at 1) " of " last-lesson))
      (ui/text t 2 (- w (length count) -1) 0 :gray count))
    (var y 2)
    (each line (wrap (lesson :text) w)
      (ui/text t (+ 10 y) 1 y :white line)
      (++ y))
    (++ y)
    (case doing
      :click (unless done (ui/button t 3 1 y 12 "Click me" (fn [] (finished :click))))
      :menu (do (ui/box t 4 1 y 6 1 lamp) (+= y 2))
      :end (ui/button t 3 1 y 14 "Open manual" (fn [] (guide))))
    (when done
      (each line (wrap (string "Done! " (lesson :praise)) w)
        (ui/text t (+ 10 y) 1 y :lime line)
        (++ y)))
    (when (> at 0) (ui/button t 5 1 -1 8 "Back" (fn [] (go (- at 1)))))
    (if (= at last-lesson)
      (ui/button t 7 21 -1 13 "Start again" (fn [] (go 0)))
      # (a double-click goes on by one)
      (ui/button t 6 11 -1 8 (if done "Next" "Skip")
                 (fn [] (when (> (- (now) since) 0.5) (go (+ at 1))))))))

(defn small? [[w h]] (or (< w (least 0)) (< h (least 1))))

(defn moved [cw ch]
  (def sized (not (deep= size [cw ch])))
  (set size [cw ch])
  (when sized (draw))
  (finished (if sized :size :move))
  (when (small? size)
    (sleep 1.5)
    (when (small? size)
      (set size [W H])
      (ui/place t 6 3 W H)
      (draw))))

(defn quit [] (close-practice) (proc/close t))

(ui/place t 6 3 W H)
(ui/menus t [["Tutorial" ["Start again" "s"] nil ["Close" "q"]]
             ["Lamp" ["Red" "r"] ["Green" "g"] ["Blue" "b"]]]
          (fn [menu item]
            (case item
              "Start again" (go 0)
              "Close" (quit)
              (do
                (set lamp ({"Red" :red "Green" :lime "Blue" :blue} item))
                (draw)
                (finished :menu)))))
(ui/on-move t moved)
(ui/on-close t quit)
(go 0)
(ui/focus t)
