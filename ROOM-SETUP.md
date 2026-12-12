# Setting up room codes (one time, about 10 minutes)

Room codes need a free Firebase Realtime Database owned by you.

1. Open https://console.firebase.google.com and sign in with your Google account.
2. Choose **Create a project**. Name it `castlora`. You can turn off Google Analytics. Finish.
3. In the left menu open **Databases & Storage** (older screens call it **Build**), then **Realtime Database**, then **Create database**.
4. Location: **Singapore (asia-southeast1)**, the closest to India. Choose **Start in locked mode**. Enable.
5. Open the **Rules** tab. Delete what is there, paste the whole of `firebase-rules.json`, and press **Publish**.
6. On the **Data** tab, copy the address shown at the top. It looks like
   `https://castlora-default-rtdb.asia-southeast1.firebasedatabase.app`
7. Castlora 1.4.1 and later already use https://castlora-default-rtdb.asia-southeast1.firebasedatabase.app.
   Otherwise, send the address to be built into the app, or paste it on each phone in
   Castlora: Menu, Settings, Online rooms, Save address.

The free Spark plan allows 100 connections at once (50 games), 1 GB of storage and 10 GB of downloads a month.
A game uses a few kilobytes. Rooms are not private: anyone who knows a code can see that game's moves.
