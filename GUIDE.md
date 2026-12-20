# Drive Cloud: full setup guide

Drive Cloud turns your computer's drive into cloud storage for your phone. You need the
computer app and the phone app.

## 1. Set up the computer

1. Install the Drive Cloud app on the Windows PC or Mac.
2. Open it and tick the drive you want to share (for example your external SSD).
3. The **Share** tab should say **Server running** with an address like `http://100.x.x.x:8080`.
   If it says the server is stopped, press **Start server**.
4. Keep "Start automatically when a shared drive is connected" ticked if you want it always on.

## 2. Connect the phone

Two ways to reach the computer:

- **Tailscale (works from anywhere):** install Tailscale on the computer and the phone, and
  sign in with the same account on both. The computer then has an address like
  `100.x.x.x`.
- **Same Wi-Fi:** works without Tailscale when the phone and computer are on the same network.
  The app still needs the computer's address.

Then pair the phone:

1. On the computer, open the **Phones** tab and press **Pair my phone**. A QR code and a 6-digit code appear.
2. On the phone, open Drive Cloud, tap **Scan the code** (or **Connect a PC (QR code)** in Settings),
   and scan the QR code.
3. The phone says it is connected. The code works once and expires after a few minutes.

If the phone says **"This phone is not paired with the PC"**, pair it again.

## 3. Turn on backup (photos, videos, WhatsApp)

1. Open **Transfers** in the app.
2. In the backup section, turn on backup and choose the backup folder on the drive.
3. Pick one of the two options:
   - **All photos and videos**: everything on the phone, including WhatsApp media.
   - **Camera only**: the camera folder only. A new switch appears underneath:
     **Include WhatsApp photos and videos**. Turn it on to add WhatsApp photos and videos.
4. Optional: turn on **Only on Wi‑Fi** to save mobile data.
5. Optional: set quiet hours or **Only while charging** to keep backup from using battery
   at bad times.

WhatsApp backup includes photos and videos that WhatsApp saves to the phone. It does not
include chats, WhatsApp documents, or voice notes.

## 4. Shortcuts and widget

- **Home-screen shortcuts:** long-press the Drive Cloud icon. You get:
  - **Back up now**: looks for new photos and videos and starts the upload.
  - **Pause backup**: pauses or resumes backup.
- **Widget:** long-press the home screen, choose **Widgets**, then **Drive Cloud**. It shows
  the free space and whether the PC is online.

## 5. The island (OPPO / ColorOS)

The transfer notice appears in the island while a file is uploading or downloading.
It doesn't show when nothing is moving. If you don't see it:

- Start a backup or a download, so something is actually moving.
- Allow notifications for Drive Cloud in phone Settings.
- On OPPO, check Settings for a live or island notification option for Drive Cloud and turn it on.

## 6. Troubleshooting

| What you see | What to do |
| --- | --- |
| "Only Tailscale connections are allowed" or "Blocked connection" in the PC log | Update the computer app to 3.8.1 or newer, or set `"any_network": true` in its `config.json`. |
| "This phone is not paired with the PC" | Pair again from the computer. |
| "Drive not connected" | Plug the drive in and tick it in the computer app. |
| Slow uploads | Use Wi‑Fi, keep the phone on charge, and keep the computer awake. |
| Backup is paused | Use the **Back up now** or **Pause backup** shortcut, or turn backup on in Transfers. |

## 7. Battery and data

- Backup checks for new photos about every 15 minutes, which is the fastest Android allows
  for background work.
- Use **Only on Wi‑Fi** and **Only while charging** to save battery and mobile data.
- Pause backup from the shortcut when you don't want anything running.
