# Online Collaborative Whiteboard & Chat — Simple Beginner Guide

No coding or terminal knowledge needed! Follow these exact clicks.

---

## 1. How to Start Everything (1 Double-Click)

1. Open the folder `03_Collaborative_Whiteboard`.
2. **Double-click** `1_START_DEMO_ALL_IN_ONE.bat`.
3. Wait about 4 seconds. **4 windows** open automatically (matching Slide 4 of `LAB Assignments.pdf`):
   - **1 Whiteboard Server Control Panel** (tracks rooms, users, accounts, shapes, and live activity).
   - **3 Logged-In Whiteboard Windows** in room **`Project Whiteboard - NSTU`** (Code: **`NSTU-01`**):
     - **Rahim (Owner)**
     - **Karim**
     - **Nayeem**

*(Pre-made demo accounts on first launch: `Rahim`, `Karim`, `Nayeem` — password for all three is **`1234`**. You can also create brand-new accounts anytime in the **Create Account** tab!)*

---

## 2. Exact 2-Minute Demo Script to Show Your Teacher

Follow these 6 easy steps in order:

1. **Show Real-Time Drawing, Shapes, Text & Named Cursors**
   - Move your mouse inside **Rahim's** canvas — point out the live colored **`Rahim`** cursor moving on **Karim's** and **Nayeem's** screens!
   - Pick **`Cloud`**, **`Rect`**, **`Arrow`**, **`Pen`**, or **`Text`** on the left dock and draw — teammates watch your live preview while dragging and see the final shape instantly.
   - *Shortcut:* Click **`Sample Diagram`** on the left dock to draw the full **Internet → Router → PC 1 / Server / PC 2** diagram from Slide 4 live across all 3 windows!

2. **Show Select/Move, Eraser & Undo/Redo**
   - In **Karim's** window, select **`Select`**, click any box, and drag it to a new position — it moves everywhere!
   - Press **`Undo`** (or `Ctrl+Z`) — it snaps right back on every screen.
   - Try **`Eraser`** on a stray line, then press **`Undo`** to bring it back.

3. **Show Integrated Real-Time Group Chat**
   - In **Rahim's** right sidebar under **Group Chat**, type `Let's add the server.` and hit Enter.
   - In **Karim's** window, reply `Done!` — timestamps and colored sender names sync immediately.

4. **Show Owner Permissions & Automatic Owner Failover**
   - Point out that **`Clear`** and **`Lock Guests`** are enabled only for **Rahim (Owner)** and disabled for **Karim** and **Nayeem** (and enforced by the server too!).
   - Click **`Lock Guests`** in Rahim's window — Karim's screen turns view-only (`LOCKED`). Click **`Unlock Guests`** to unlock.
   - Close **Rahim's** window completely — watch **Karim** automatically get promoted to **`Karim (Owner)`** with a system notice in chat!

5. **Show Late-Joiner Full Board Sync (Event Sourcing)**
   - On the Server Control Panel, click **`+ Open New User Window`**.
   - Click **Create Account**, register a brand-new user (e.g., `Sakib` / `1234`), then double-click room **`NSTU-01`**!
   - Even though `Sakib` joined late, the entire existing diagram and chat history appear immediately.

6. **Show Save PNG & Save/Load Vector JSON**
   - Click **`Save PNG`** to export a crisp image into `saved_boards\`.
   - Click **`Save JSON`** to save editable vectors, click **`Clear`**, then click **`Load JSON`** (as Owner) to restore the full diagram across every user's screen!

---

## 3. How to Demo on 2+ Laptops (Same Wi-Fi or Phone Hotspot)

1. Connect all laptops to the same Wi-Fi (or your phone hotspot).
2. On **Laptop 1 (Server)**, double-click **`2_START_SERVER_ONLY.bat`**, then click **`Copy LAN IP`** (example: `192.168.0.105:5250`).
3. On **Laptop 2 / Laptop 3**, double-click **`3_OPEN_WHITEBOARD_CLIENT.bat`**, type Laptop 1's IP in the top-right **Server:** box, sign in (or click a Quick Demo Login button), and join the Room Code (`NSTU-01`).
   *(If Windows Firewall prompts for Java on Private Networks, click **Allow access**.)*

---

## 4. What Each File Does

| Double-Click File | What It Does |
|---|---|
| `1_START_DEMO_ALL_IN_ONE.bat` | Compiles + opens Server + Rahim (Owner), Karim & Nayeem in room `NSTU-01` |
| `2_START_SERVER_ONLY.bat` | Opens only the Whiteboard Server Control Panel |
| `3_OPEN_WHITEBOARD_CLIENT.bat` | Opens a fresh Login / Room Browser window |
| `4_RUN_AUTOMATED_TESTS.bat` | Runs 9 automated checks (auth, total order, late join, RBAC, failover, export) |

---

## 5. Top 5 Viva Questions & Simple Answers

1. **Q: Why send vector operations instead of PNG canvas screenshots?**  
   *A:* A single vector shape is ~120 bytes vs. 1–4 MB for an image (~10,000× less bandwidth). Vectors also enable crisp anti-aliasing, selecting/moving shapes, object-level erasing, per-user Undo/Redo, and exact replay for late joiners.

2. **Q: How do you guarantee every user sees the exact same overlapping shapes on top?**  
   *A:* Each room's `RoomContext` acts as a **single-order sequencer** assigning a strictly increasing `id` (`1, 2, 3...`) before broadcasting. Every client sorts shapes in a `TreeMap` by that canonical `id`, achieving **total ordering**.

3. **Q: How are user passwords secured?**  
   *A:* Passwords are never stored in plain text. `AuthService` hashes every password with **`PBKDF2WithHmacSHA256`** (65,536 iterations + a unique 16-byte random salt per user) and verifies logins in constant time (`MessageDigest.isEqual`).

4. **Q: What happens if a non-owner tries to clear the board or if the Owner disconnects?**  
   *A:* The server enforces **RBAC** on every command — non-owner `BOARD_CLEAR`, `ROOM_LOCK`, `KICK_USER`, or `BOARD_IMPORT` frames are rejected with `FORBIDDEN`. If the Owner disconnects, `RoomContext` automatically promotes the next longest-tenured member in join order (`LinkedHashMap`) to **Owner**.

5. **Q: What if one slow client stalls on Wi-Fi — does it freeze everyone else's drawing?**  
   *A:* No. Each `ClientConnection` has its own **bounded outbound queue** drained by a dedicated writer thread, and ephemeral events (`CURSOR`, `PREVIEW`) are dropped first under congestion so one slow client never blocks room broadcasts.
