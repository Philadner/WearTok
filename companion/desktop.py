"""WearTok desktop companion. Run with Python 3.10 or newer."""
import queue
import threading
import tkinter as tk
from tkinter import filedialog, ttk

from home import collect
from mirror import mirror
from refresh import link_feed
import remote
from send import send


def main():
    root = tk.Tk()
    root.title("WearTok")
    root.minsize(510, 448)
    root.columnconfigure(0, weight=1)
    root.rowconfigure(0, weight=1)
    panel = ttk.Frame(root, padding=22)
    panel.grid(sticky="nsew")
    panel.columnconfigure(1, weight=1)
    panel.rowconfigure(4, weight=1)
    status = tk.StringVar(value="Connect your watch via ADB before sending.")
    ttk.Label(panel, text="WearTok", font=("Segoe UI", 19, "bold")).grid(row=0, columnspan=3, sticky="w")
    ttk.Button(panel, text="Phone remote", command=lambda: remote.dialog(root)).grid(row=0, column=2, sticky="e")
    ttk.Label(panel, text="ADB serial").grid(row=2, column=0, sticky="w")
    device = ttk.Entry(panel)
    device.grid(row=2, column=1, sticky="ew")
    ttk.Label(panel, text=" Optional for one device").grid(row=2, column=2, sticky="w")
    ttk.Label(panel, text="Paste a feed export or add links and MP4s, one per line.").grid(
        row=3, columnspan=3, sticky="w", pady=(22, 6))
    entries = tk.Text(panel, height=9, width=56, wrap="word", undo=True, padx=6, pady=6)
    entries.grid(row=4, columnspan=3, sticky="nsew")
    actions = ttk.Frame(panel)
    actions.grid(row=5, columnspan=3, sticky="ew", pady=8)
    ttk.Separator(panel).grid(row=6, columnspan=3, sticky="ew", pady=10)

    def add_files():
        files = filedialog.askopenfilenames(filetypes=[("MP4 videos", "*.mp4")])
        if files:
            if entries.get("1.0", "end-1c") and not entries.get("1.0", "end-1c").endswith("\n"):
                entries.insert("end", "\n")
            entries.insert("end", "\n".join(files) + "\n")
            entries.see("end")

    events = queue.Queue()
    cancel = threading.Event()

    def start(task):
        app = "tiktok"
        serial = device.get().strip() or None
        items = entries.get("1.0", "end-1c").splitlines()
        for widget in (device, add, upload, share, entries, recommendations, link):
            widget.configure(state="disabled")
        if task != "send":
            stop.configure(state="normal")
        cancel.clear()
        status.set("Checking your watch…")

        def worker():
            try:
                def update(text):
                    events.put((text, False))

                if task == "import":
                    text = collect(app, cancel, update)
                    if text:
                        events.put((text, "preview"))
                        result = "Review your feed, then choose Send to watch. Keep the first line intact."
                    else:
                        result = "Import cancelled or expired."
                elif task == "mirror":
                    result = mirror(app, serial, update, cancel)
                elif task == "link":
                    result = link_feed(app, serial, update, cancel)
                else:
                    result = send(app, items, serial, update)
            except Exception as error:
                result = str(error)
            events.put((result, True))

        threading.Thread(target=worker).start()

    def refresh():
        while not events.empty():
            message, finished = events.get()
            if finished == "preview":
                entries.configure(state="normal")
                entries.edit_separator()
                entries.delete("1.0", "end")
                entries.insert("1.0", message)
                entries.edit_separator()
                continue
            status.set(message)
            if finished:
                for widget in (device, add, upload, share, entries, recommendations, link):
                    widget.configure(state="normal")
                stop.configure(state="disabled")
        root.after(100, refresh)

    add = ttk.Button(actions, text="Add MP4s…", command=add_files)
    add.pack(side="left")
    recommendations = ttk.Button(actions, text="Import browser feed", command=lambda: start("import"))
    recommendations.pack(side="left", padx=8)
    upload = ttk.Button(actions, text="Send to watch", command=lambda: start("send"))
    upload.pack(side="right")
    live = ttk.Frame(panel)
    live.grid(row=7, columnspan=3, sticky="ew")
    share = ttk.Button(live, text="Share a browser tab", command=lambda: start("mirror"))
    share.pack(side="left")
    link = ttk.Button(live, text="Link feed for 15 min", command=lambda: start("link"))
    link.pack(side="left", padx=8)
    stop = ttk.Button(live, text="Stop", command=cancel.set, state="disabled")
    stop.pack(side="right")
    ttk.Label(panel, textvariable=status, wraplength=480).grid(row=8, columnspan=3, sticky="w", pady=(12, 0))

    def close():
        cancel.set()
        root.destroy()

    root.protocol("WM_DELETE_WINDOW", close)
    refresh()
    root.mainloop()


if __name__ == "__main__":
    main()
