const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_player_1";
const BOB_UID = "bob_player_2";
const CHARLIE_UID = "charlie_outsider_3";

const VALID_PUZZLE =
  "530070000600195000098000060800060003400803001700020006060000280000419005000080079";
const VALID_SOLUTION =
  "534678912672195348198342567859761423426853791713924856961537284287419635345286179";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastTime(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
}

function futureTime(offsetMs = 600_000) {
  return new Date(Date.now() + offsetMs);
}

function pairId(uidA, uidB) {
  return uidA < uidB ? `${uidA}__${uidB}` : `${uidB}__${uidA}`;
}

function makeProfilePayload(uid, displayName, ts, accountName = "Private Account") {
  return {
    userId: uid,
    accountName,
    displayName,
    username: "",
    easyRating: 1200,
    easyWins: 0,
    easyLosses: 0,
    mediumRating: 1200,
    mediumWins: 0,
    mediumLosses: 0,
    hardRating: 1200,
    hardWins: 0,
    hardLosses: 0,
    lastAppliedMatchId: "",
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeLeaderboardPayload(uid, displayName, difficulty, ts, username = "") {
  return {
    userId: uid,
    displayName,
    username,
    difficulty,
    rating: 1200,
    wins: 0,
    losses: 0,
    lastAppliedMatchId: "",
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeQueuePayload(uid, displayName, difficulty, rating, ts) {
  return {
    userId: uid,
    displayName,
    difficulty,
    rating,
    status: "waiting",
    matchId: "",
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeMatchPayload(p1, p2, difficulty, ts, matchType = "ranked", inviteId = "") {
  return {
    matchType,
    inviteId,
    difficulty,
    player1Id: p1,
    player2Id: p2,
    player1Name: "Alice",
    player2Name: "Bob",
    player1Rating: 1200,
    player2Rating: 1210,
    puzzleDigits: VALID_PUZZLE,
    solutionDigits: VALID_SOLUTION,
    editableCount: 51,
    status: "active",
    player1Solved: 0,
    player2Solved: 0,
    player1Mistakes: 0,
    player2Mistakes: 0,
    winnerId: "",
    finishReason: "",
    winnerTimeSeconds: 0,
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeInvitePayload({
  senderId,
  senderDisplayName,
  senderUsername,
  recipientId,
  recipientDisplayName,
  recipientUsername,
  difficulty,
  ts,
  expiresAt,
}) {
  return {
    senderId,
    senderDisplayName,
    senderUsername,
    recipientId,
    recipientDisplayName,
    recipientUsername,
    difficulty,
    status: "pending",
    matchId: "",
    expiresAt,
    createdAt: ts,
    updatedAt: ts,
  };
}

async function seedUserWithUsername(uid, displayName, username, accountName = "Private Name") {
  const ts = pastTime(10000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("playerProfiles")
      .doc(uid)
      .set({ ...makeProfilePayload(uid, displayName, ts, accountName), username });
    if (username) {
      await db.collection("usernames").doc(username).set({
        username,
        userId: uid,
        displayName,
        createdAt: ts,
        updatedAt: ts,
      });
    }
  });
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

// --- 1. UNAUTHENTICATED DENIAL ---

test("Unauthenticated users are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const ts = pastTime();

  await assertFails(unauthDb.collection("playerProfiles").doc(ALICE_UID).get());
  await assertFails(
    unauthDb
      .collection("playerProfiles")
      .doc(ALICE_UID)
      .set(makeProfilePayload(ALICE_UID, "Alice", ts))
  );
  await assertFails(unauthDb.collection("usernames").doc("alice_zen").get());
  await assertFails(unauthDb.collection("usernames").get());
  await assertFails(
    unauthDb.collection("friendInvites").doc(pairId(ALICE_UID, BOB_UID)).get()
  );
  await assertFails(
    unauthDb
      .collection("leaderboards")
      .doc("medium")
      .collection("entries")
      .where("rating", ">=", 100)
      .get()
  );
  await assertFails(
    unauthDb
      .collection("queues")
      .doc("easy")
      .collection("players")
      .where("status", "==", "waiting")
      .get()
  );
  await assertFails(unauthDb.collection("matches").doc("match_1").get());
});

// --- 2. PRIVATE PROFILE & ATOMIC UNIQUE USERNAME CLAIMS ---

test("Profile & Usernames: private accountName isolation, atomic username claim/swap, no scraping, theft blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastTime(5000);

  // Valid initial profile with private accountName
  await assertSucceeds(
    aliceDb
      .collection("playerProfiles")
      .doc(ALICE_UID)
      .set(makeProfilePayload(ALICE_UID, "Alice", ts, "Alice Private Legal Name"))
  );
  await assertSucceeds(
    bobDb
      .collection("playerProfiles")
      .doc(BOB_UID)
      .set(makeProfilePayload(BOB_UID, "Bob", ts, "Bob Private Legal Name"))
  );

  // Bob CANNOT read Alice's private playerProfile (accountName stays private)
  await assertFails(bobDb.collection("playerProfiles").doc(ALICE_UID).get());

  // Alice CANNOT claim username in profile without atomically creating /usernames/alice_zen
  await assertFails(
    aliceDb.collection("playerProfiles").doc(ALICE_UID).update({
      username: "alice_zen",
      updatedAt: pastTime(2000),
    })
  );

  // Alice CANNOT create orphan /usernames/alice_zen without updating her profile
  await assertFails(
    aliceDb.collection("usernames").doc("alice_zen").set({
      username: "alice_zen",
      userId: ALICE_UID,
      displayName: "Alice",
      createdAt: pastTime(2000),
      updatedAt: pastTime(2000),
    })
  );

  // Reserved username is rejected
  const reservedBatch = aliceDb.batch();
  const rTs = pastTime(1800);
  reservedBatch.set(aliceDb.collection("usernames").doc("admin"), {
    username: "admin",
    userId: ALICE_UID,
    displayName: "Alice",
    createdAt: rTs,
    updatedAt: rTs,
  });
  reservedBatch.update(aliceDb.collection("playerProfiles").doc(ALICE_UID), {
    username: "admin",
    updatedAt: rTs,
  });
  await assertFails(reservedBatch.commit());

  // Atomic claim of "alice_zen" + private accountName + public displayName update succeeds
  const claimTs = pastTime(1500);
  const claimBatch = aliceDb.batch();
  claimBatch.set(aliceDb.collection("usernames").doc("alice_zen"), {
    username: "alice_zen",
    userId: ALICE_UID,
    displayName: "Alice Zen",
    createdAt: claimTs,
    updatedAt: claimTs,
  });
  claimBatch.update(aliceDb.collection("playerProfiles").doc(ALICE_UID), {
    accountName: "Alice Secret",
    displayName: "Alice Zen",
    username: "alice_zen",
    updatedAt: claimTs,
  });
  await assertSucceeds(claimBatch.commit());

  // Bob can look up "alice_zen" by EXACT document ID, but CANNOT list/scrape /usernames
  await assertSucceeds(bobDb.collection("usernames").doc("alice_zen").get());
  await assertFails(bobDb.collection("usernames").get());

  // Bob CANNOT steal "alice_zen"
  const stealTs = pastTime(1200);
  const stealBatch = bobDb.batch();
  stealBatch.set(bobDb.collection("usernames").doc("alice_zen"), {
    username: "alice_zen",
    userId: BOB_UID,
    displayName: "Bob",
    createdAt: stealTs,
    updatedAt: stealTs,
  });
  stealBatch.update(bobDb.collection("playerProfiles").doc(BOB_UID), {
    username: "alice_zen",
    updatedAt: stealTs,
  });
  await assertFails(stealBatch.commit());

  // Alice atomically renames her username from "alice_zen" -> "alice_master" and releases old handle
  const swapTs = pastTime(800);
  const swapBatch = aliceDb.batch();
  swapBatch.delete(aliceDb.collection("usernames").doc("alice_zen"));
  swapBatch.set(aliceDb.collection("usernames").doc("alice_master"), {
    username: "alice_master",
    userId: ALICE_UID,
    displayName: "Alice Master",
    createdAt: swapTs,
    updatedAt: swapTs,
  });
  swapBatch.update(aliceDb.collection("playerProfiles").doc(ALICE_UID), {
    displayName: "Alice Master",
    username: "alice_master",
    updatedAt: swapTs,
  });
  await assertSucceeds(swapBatch.commit());
});

// --- 3. FRIEND INVITES: SELF-INVITE, DUPLICATE PENDING, EXPIRY, ATOMIC ACCEPT & ELO ISOLATION ---

test("FriendInvites: blocks self-invite, duplicate pending, expired accept; allows atomic friendly match & blocks Elo impact", async () => {
  await seedUserWithUsername(ALICE_UID, "Alice", "alice_zen");
  await seedUserWithUsername(BOB_UID, "Bob", "bob_zen");
  await seedUserWithUsername(CHARLIE_UID, "Charlie", "charlie_zen");

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const abPair = pairId(ALICE_UID, BOB_UID);
  const ts = pastTime(3000);

  // Self-invite is strictly rejected
  await assertFails(
    aliceDb
      .collection("friendInvites")
      .doc(pairId(ALICE_UID, ALICE_UID))
      .set(
        makeInvitePayload({
          senderId: ALICE_UID,
          senderDisplayName: "Alice",
          senderUsername: "alice_zen",
          recipientId: ALICE_UID,
          recipientDisplayName: "Alice",
          recipientUsername: "alice_zen",
          difficulty: "medium",
          ts,
          expiresAt: futureTime(),
        })
      )
  );

  // Wrong non-deterministic document ID is rejected
  await assertFails(
    aliceDb
      .collection("friendInvites")
      .doc("random_invite_id_999")
      .set(
        makeInvitePayload({
          senderId: ALICE_UID,
          senderDisplayName: "Alice",
          senderUsername: "alice_zen",
          recipientId: BOB_UID,
          recipientDisplayName: "Bob",
          recipientUsername: "bob_zen",
          difficulty: "medium",
          ts,
          expiresAt: futureTime(),
        })
      )
  );

  // Alice sends valid private invite to Bob
  await assertSucceeds(
    aliceDb
      .collection("friendInvites")
      .doc(abPair)
      .set(
        makeInvitePayload({
          senderId: ALICE_UID,
          senderDisplayName: "Alice",
          senderUsername: "alice_zen",
          recipientId: BOB_UID,
          recipientDisplayName: "Bob",
          recipientUsername: "bob_zen",
          difficulty: "medium",
          ts,
          expiresAt: futureTime(),
        })
      )
  );

  // Scoped incoming & outgoing queries succeed; outsider Charlie is denied
  await assertSucceeds(
    bobDb.collection("friendInvites").where("recipientId", "==", BOB_UID).limit(30).get()
  );
  await assertSucceeds(
    aliceDb.collection("friendInvites").where("senderId", "==", ALICE_UID).limit(30).get()
  );
  await assertFails(charlieDb.collection("friendInvites").doc(abPair).get());

  // Duplicate pending invite (from Alice or reverse from Bob) is strictly rejected while pending & unexpired
  await assertFails(
    aliceDb
      .collection("friendInvites")
      .doc(abPair)
      .set(
        makeInvitePayload({
          senderId: ALICE_UID,
          senderDisplayName: "Alice",
          senderUsername: "alice_zen",
          recipientId: BOB_UID,
          recipientDisplayName: "Bob",
          recipientUsername: "bob_zen",
          difficulty: "hard",
          ts: pastTime(2000),
          expiresAt: futureTime(),
        })
      )
  );
  await assertFails(
    bobDb
      .collection("friendInvites")
      .doc(abPair)
      .set(
        makeInvitePayload({
          senderId: BOB_UID,
          senderDisplayName: "Bob",
          senderUsername: "bob_zen",
          recipientId: ALICE_UID,
          recipientDisplayName: "Alice",
          recipientUsername: "alice_zen",
          difficulty: "easy",
          ts: pastTime(2000),
          expiresAt: futureTime(),
        })
      )
  );

  // Sender Alice CANNOT decline or accept her own invite; Recipient Bob CANNOT cancel Alice's invite
  await assertFails(
    aliceDb.collection("friendInvites").doc(abPair).update({
      status: "declined",
      updatedAt: pastTime(1500),
    })
  );
  await assertFails(
    bobDb.collection("friendInvites").doc(abPair).update({
      status: "cancelled",
      updatedAt: pastTime(1500),
    })
  );

  // Bob CANNOT forge a friendly match without updating the invite to accepted
  await assertFails(
    bobDb
      .collection("matches")
      .doc("friendly_forged_1")
      .set(makeMatchPayload(ALICE_UID, BOB_UID, "medium", pastTime(1400), "friendly", abPair))
  );

  // Bob atomically accepts the invite + creates the friendly 1v1 match
  const acceptTs = pastTime(1200);
  const acceptBatch = bobDb.batch();
  acceptBatch.set(
    bobDb.collection("matches").doc("friendly_match_1"),
    makeMatchPayload(ALICE_UID, BOB_UID, "medium", acceptTs, "friendly", abPair)
  );
  acceptBatch.update(bobDb.collection("friendInvites").doc(abPair), {
    status: "accepted",
    matchId: "friendly_match_1",
    updatedAt: acceptTs,
  });
  await assertSucceeds(acceptBatch.commit());

  // Cannot re-invite while friendly_match_1 is still active
  await assertFails(
    aliceDb
      .collection("friendInvites")
      .doc(abPair)
      .set(
        makeInvitePayload({
          senderId: ALICE_UID,
          senderDisplayName: "Alice",
          senderUsername: "alice_zen",
          recipientId: BOB_UID,
          recipientDisplayName: "Bob",
          recipientUsername: "bob_zen",
          difficulty: "easy",
          ts: pastTime(1000),
          expiresAt: futureTime(),
        })
      )
  );

  // Bob wins the friendly match
  await assertSucceeds(
    bobDb.collection("matches").doc("friendly_match_1").update({
      player2Solved: 51,
      player2Mistakes: 0,
      status: "completed",
      winnerId: BOB_UID,
      finishReason: "solved",
      winnerTimeSeconds: 88,
      updatedAt: pastTime(800),
    })
  );

  // CRITICAL: Completed FRIENDLY match CANNOT update Elo on playerProfiles or leaderboards!
  await assertFails(
    bobDb.collection("playerProfiles").doc(BOB_UID).update({
      mediumRating: 1216,
      mediumWins: 1,
      lastAppliedMatchId: "friendly_match_1",
      updatedAt: pastTime(600),
    })
  );

  await assertSucceeds(
    bobDb
      .collection("leaderboards")
      .doc("medium")
      .collection("entries")
      .doc(BOB_UID)
      .set(makeLeaderboardPayload(BOB_UID, "Bob", "medium", pastTime(700), "bob_zen"))
  );
  await assertFails(
    bobDb
      .collection("leaderboards")
      .doc("medium")
      .collection("entries")
      .doc(BOB_UID)
      .update({
        rating: 1216,
        wins: 1,
        lastAppliedMatchId: "friendly_match_1",
        updatedAt: pastTime(500),
      })
  );

  // Once friendly match is completed, Alice can send a fresh invite to Bob
  await assertSucceeds(
    aliceDb
      .collection("friendInvites")
      .doc(abPair)
      .set(
        makeInvitePayload({
          senderId: ALICE_UID,
          senderDisplayName: "Alice",
          senderUsername: "alice_zen",
          recipientId: BOB_UID,
          recipientDisplayName: "Bob",
          recipientUsername: "bob_zen",
          difficulty: "hard",
          ts: pastTime(400),
          expiresAt: futureTime(),
        })
      )
  );

  // Sender Alice cancels pending invite
  await assertSucceeds(
    aliceDb.collection("friendInvites").doc(abPair).update({
      status: "cancelled",
      updatedAt: pastTime(200),
    })
  );
});

test("FriendInvites: expired pending invite cannot be accepted, can be marked expired or replaced", async () => {
  await seedUserWithUsername(ALICE_UID, "Alice", "alice_zen");
  await seedUserWithUsername(BOB_UID, "Bob", "bob_zen");
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const abPair = pairId(ALICE_UID, BOB_UID);

  // Seed an already-expired pending invite
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("friendInvites")
      .doc(abPair)
      .set(
        makeInvitePayload({
          senderId: ALICE_UID,
          senderDisplayName: "Alice",
          senderUsername: "alice_zen",
          recipientId: BOB_UID,
          recipientDisplayName: "Bob",
          recipientUsername: "bob_zen",
          difficulty: "easy",
          ts: pastTime(900_000),
          expiresAt: pastTime(60_000),
        })
      );
  });

  // Accepting an expired invite MUST fail
  const acceptTs = pastTime(1000);
  const badBatch = bobDb.batch();
  badBatch.set(
    bobDb.collection("matches").doc("expired_match_1"),
    makeMatchPayload(ALICE_UID, BOB_UID, "easy", acceptTs, "friendly", abPair)
  );
  badBatch.update(bobDb.collection("friendInvites").doc(abPair), {
    status: "accepted",
    matchId: "expired_match_1",
    updatedAt: acceptTs,
  });
  await assertFails(badBatch.commit());

  // Marking the stale invite as expired succeeds
  await assertSucceeds(
    bobDb.collection("friendInvites").doc(abPair).update({
      status: "expired",
      updatedAt: pastTime(500),
    })
  );
});

// --- 4. RANKED LEADERBOARDS, QUEUES, ATOMIC MATCH CLAIM & TERMINAL LOCK ---

test("Ranked flow: queues, atomic match claim, per-player progress, terminal lock, and per-level Elo isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const ts = pastTime(8000);

  await assertSucceeds(
    aliceDb
      .collection("playerProfiles")
      .doc(ALICE_UID)
      .set(makeProfilePayload(ALICE_UID, "Alice", ts))
  );
  await assertSucceeds(
    aliceDb
      .collection("leaderboards")
      .doc("medium")
      .collection("entries")
      .doc(ALICE_UID)
      .set(makeLeaderboardPayload(ALICE_UID, "Alice", "medium", ts))
  );
  await assertSucceeds(
    aliceDb
      .collection("leaderboards")
      .doc("hard")
      .collection("entries")
      .doc(ALICE_UID)
      .set(makeLeaderboardPayload(ALICE_UID, "Alice", "hard", ts))
  );

  // Alice and Bob enter medium ranked queue
  await assertSucceeds(
    aliceDb
      .collection("queues")
      .doc("medium")
      .collection("players")
      .doc(ALICE_UID)
      .set(makeQueuePayload(ALICE_UID, "Alice", "medium", 1200, ts))
  );
  await assertSucceeds(
    bobDb
      .collection("queues")
      .doc("medium")
      .collection("players")
      .doc(BOB_UID)
      .set(makeQueuePayload(BOB_UID, "Bob", "medium", 1210, ts))
  );

  // Unpaired ranked match creation without atomic queue claim is rejected
  await assertFails(
    bobDb
      .collection("matches")
      .doc("unpaired_ranked_match")
      .set(makeMatchPayload(ALICE_UID, BOB_UID, "medium", pastTime(4000), "ranked", ""))
  );

  // Atomic batch: create ranked match + mark both queue entries matched succeeds
  const matchTs = pastTime(3500);
  const batch = bobDb.batch();
  batch.set(
    bobDb.collection("matches").doc("match_med_1"),
    makeMatchPayload(ALICE_UID, BOB_UID, "medium", matchTs, "ranked", "")
  );
  batch.update(
    bobDb.collection("queues").doc("medium").collection("players").doc(ALICE_UID),
    { status: "matched", matchId: "match_med_1", updatedAt: matchTs }
  );
  batch.update(
    bobDb.collection("queues").doc("medium").collection("players").doc(BOB_UID),
    { status: "matched", matchId: "match_med_1", updatedAt: matchTs }
  );
  await assertSucceeds(batch.commit());

  // Outsider Charlie cannot read match
  await assertFails(charlieDb.collection("matches").doc("match_med_1").get());

  // Alice cannot tamper with matchType or Bob's progress
  await assertFails(
    aliceDb.collection("matches").doc("match_med_1").update({
      matchType: "friendly",
      updatedAt: pastTime(3000),
    })
  );
  await assertFails(
    aliceDb.collection("matches").doc("match_med_1").update({
      player2Mistakes: 3,
      updatedAt: pastTime(3000),
    })
  );

  // Alice solves board first and finishes match
  await assertSucceeds(
    aliceDb.collection("matches").doc("match_med_1").update({
      player1Solved: 51,
      player1Mistakes: 0,
      status: "completed",
      winnerId: ALICE_UID,
      finishReason: "solved",
      winnerTimeSeconds: 105,
      updatedAt: pastTime(2000),
    })
  );

  // Terminal lock prevents Bob from overwriting completed match
  await assertFails(
    bobDb.collection("matches").doc("match_med_1").update({
      player2Solved: 51,
      status: "completed",
      winnerId: BOB_UID,
      finishReason: "solved",
      winnerTimeSeconds: 108,
      updatedAt: pastTime(1500),
    })
  );

  // Alice applies completed RANKED medium match to medium leaderboard & profile
  await assertSucceeds(
    aliceDb
      .collection("leaderboards")
      .doc("medium")
      .collection("entries")
      .doc(ALICE_UID)
      .update({
        rating: 1217,
        wins: 1,
        lastAppliedMatchId: "match_med_1",
        updatedAt: pastTime(1000),
      })
  );

  // Alice CANNOT apply medium match to hard leaderboard
  await assertFails(
    aliceDb
      .collection("leaderboards")
      .doc("hard")
      .collection("entries")
      .doc(ALICE_UID)
      .update({
        rating: 1217,
        wins: 1,
        lastAppliedMatchId: "match_med_1",
        updatedAt: pastTime(900),
      })
  );

  // Alice CANNOT apply same match twice
  await assertFails(
    aliceDb
      .collection("leaderboards")
      .doc("medium")
      .collection("entries")
      .doc(ALICE_UID)
      .update({
        rating: 1233,
        wins: 2,
        lastAppliedMatchId: "match_med_1",
        updatedAt: pastTime(800),
      })
  );
});
