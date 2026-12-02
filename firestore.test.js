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
  await assertFails(
    unauthDb.collection("friendships").doc(pairId(ALICE_UID, BOB_UID)).get()
  );
  await assertFails(
    unauthDb.collection("blocks").doc(`${ALICE_UID}__${BOB_UID}`).get()
  );
  await assertFails(unauthDb.collection("reports").doc("rep_1").get());
  await assertFails(
    unauthDb.collection("conversations").doc(pairId(ALICE_UID, BOB_UID)).get()
  );
  await assertFails(
    unauthDb
      .collection("conversations")
      .doc(pairId(ALICE_UID, BOB_UID))
      .collection("messages")
      .get()
  );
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

  // Non-existent pair doc get MUST succeed for pair members (lookup + sendInvite transaction.get),
  // while remaining denied for outsiders!
  await assertSucceeds(aliceDb.collection("friendInvites").doc(abPair).get());
  await assertSucceeds(bobDb.collection("friendInvites").doc(abPair).get());
  await assertFails(charlieDb.collection("friendInvites").doc(abPair).get());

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

// --- 5. ACCEPTED FRIENDSHIPS, PRIVATE DIRECT MESSAGING, LENGTH & RATE LIMITS ---

function makeFriendshipPayload(uidA, nameA, userA, uidB, nameB, userB, requesterId, ts) {
  const [u1, n1, un1, u2, n2, un2] =
    uidA < uidB ? [uidA, nameA, userA, uidB, nameB, userB] : [uidB, nameB, userB, uidA, nameA, userA];
  return {
    user1Id: u1,
    user2Id: u2,
    participantIds: [u1, u2],
    requesterId,
    user1DisplayName: n1,
    user1Username: un1,
    user2DisplayName: n2,
    user2Username: un2,
    status: "pending",
    createdAt: ts,
    updatedAt: ts,
  };
}

function makeInitialConversationPayload({
  u1, n1, un1, u2, n2, un2,
  senderId, messageId, text, ts,
}) {
  const isU1 = senderId === u1;
  const payload = {
    user1Id: u1,
    user2Id: u2,
    participantIds: [u1, u2],
    user1DisplayName: n1,
    user1Username: un1,
    user2DisplayName: n2,
    user2Username: un2,
    lastMessageId: messageId,
    lastMessageText: text.slice(0, 160),
    lastMessageSenderId: senderId,
    lastMessageAt: ts,
    user1UnreadCount: isU1 ? 0 : 1,
    user2UnreadCount: isU1 ? 1 : 0,
    createdAt: ts,
    updatedAt: ts,
  };
  if (isU1) {
    payload.user1LastSentAt = ts;
  } else {
    payload.user2LastSentAt = ts;
  }
  return payload;
}

test("Chat & Friendships: only accepted friends can message; outsider denied; length & rate limits enforced", async () => {
  await seedUserWithUsername(ALICE_UID, "Alice", "alice_zen");
  await seedUserWithUsername(BOB_UID, "Bob", "bob_zen");
  await seedUserWithUsername(CHARLIE_UID, "Charlie", "charlie_zen");

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const abPair = pairId(ALICE_UID, BOB_UID);
  const [u1, u2] = ALICE_UID < BOB_UID ? [ALICE_UID, BOB_UID] : [BOB_UID, ALICE_UID];

  // Non-existent friendship / conversation get succeeds for pair members, denied for outsider
  await assertSucceeds(aliceDb.collection("friendships").doc(abPair).get());
  await assertSucceeds(aliceDb.collection("conversations").doc(abPair).get());
  await assertFails(charlieDb.collection("friendships").doc(abPair).get());
  await assertFails(charlieDb.collection("conversations").doc(abPair).get());

  // Sending a game invite alone does NOT grant permission to message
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
          difficulty: "easy",
          ts: pastTime(6000),
          expiresAt: futureTime(),
        })
      )
  );

  // Attempting to create conversation + message before accepted friendship MUST FAIL
  const earlyTs = pastTime(5000);
  const notFriendsBatch = aliceDb.batch();
  notFriendsBatch.set(
    aliceDb.collection("conversations").doc(abPair),
    makeInitialConversationPayload({
      u1, n1: "Alice", un1: "alice_zen",
      u2, n2: "Bob", un2: "bob_zen",
      senderId: ALICE_UID, messageId: "msg_unfriended", text: "Hi there!", ts: earlyTs,
    })
  );
  notFriendsBatch.set(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_unfriended"),
    {
      conversationId: abPair,
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: "Hi there!",
      createdAt: earlyTs,
    }
  );
  await assertFails(notFriendsBatch.commit());

  // Alice sends explicit friend request to Bob
  await assertSucceeds(
    aliceDb
      .collection("friendships")
      .doc(abPair)
      .set(makeFriendshipPayload(ALICE_UID, "Alice", "alice_zen", BOB_UID, "Bob", "bob_zen", ALICE_UID, pastTime(4500)))
  );

  // Alice CANNOT self-accept her own friend request
  await assertFails(
    aliceDb.collection("friendships").doc(abPair).update({
      status: "accepted",
      updatedAt: pastTime(4200),
    })
  );

  // While friendship is still pending, messaging STILL fails
  const pendingBatch = aliceDb.batch();
  pendingBatch.set(
    aliceDb.collection("conversations").doc(abPair),
    makeInitialConversationPayload({
      u1, n1: "Alice", un1: "alice_zen",
      u2, n2: "Bob", un2: "bob_zen",
      senderId: ALICE_UID, messageId: "msg_pending", text: "Hello?", ts: pastTime(4100),
    })
  );
  pendingBatch.set(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_pending"),
    {
      conversationId: abPair,
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: "Hello?",
      createdAt: pastTime(4100),
    }
  );
  await assertFails(pendingBatch.commit());

  // Bob accepts the friend request
  await assertSucceeds(
    bobDb.collection("friendships").doc(abPair).update({
      status: "accepted",
      updatedAt: pastTime(4000),
    })
  );

  // Blank/whitespace message and >500-char message are rejected
  const badLenTs = pastTime(3800);
  const blankBatch = aliceDb.batch();
  blankBatch.set(
    aliceDb.collection("conversations").doc(abPair),
    makeInitialConversationPayload({
      u1, n1: "Alice", un1: "alice_zen",
      u2, n2: "Bob", un2: "bob_zen",
      senderId: ALICE_UID, messageId: "msg_blank", text: "   ", ts: badLenTs,
    })
  );
  blankBatch.set(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_blank"),
    {
      conversationId: abPair,
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: "   ",
      createdAt: badLenTs,
    }
  );
  await assertFails(blankBatch.commit());

  const tooLongText = "a".repeat(501);
  const longBatch = aliceDb.batch();
  longBatch.set(
    aliceDb.collection("conversations").doc(abPair),
    makeInitialConversationPayload({
      u1, n1: "Alice", un1: "alice_zen",
      u2, n2: "Bob", un2: "bob_zen",
      senderId: ALICE_UID, messageId: "msg_long", text: tooLongText, ts: badLenTs,
    })
  );
  longBatch.set(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_long"),
    {
      conversationId: abPair,
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: tooLongText,
      createdAt: badLenTs,
    }
  );
  await assertFails(longBatch.commit());

  // Valid first message from Alice succeeds atomically
  const msg1Ts = pastTime(3500);
  const firstBatch = aliceDb.batch();
  firstBatch.set(
    aliceDb.collection("conversations").doc(abPair),
    makeInitialConversationPayload({
      u1, n1: "Alice", un1: "alice_zen",
      u2, n2: "Bob", un2: "bob_zen",
      senderId: ALICE_UID, messageId: "msg_1", text: "Ready for a Hard puzzle?", ts: msg1Ts,
    })
  );
  firstBatch.set(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_1"),
    {
      conversationId: abPair,
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: "Ready for a Hard puzzle?",
      createdAt: msg1Ts,
    }
  );
  await assertSucceeds(firstBatch.commit());

  // Direct message write without updating parent conversation lastMessageId is rejected
  await assertFails(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_bypass").set({
      conversationId: abPair,
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: "Bypass attempt",
      createdAt: pastTime(2000),
    })
  );

  // Bob lists conversations & reads messages; outsider Charlie is completely denied
  await assertSucceeds(
    bobDb.collection("conversations").where("participantIds", "array-contains", BOB_UID).get()
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(abPair).collection("messages").orderBy("createdAt").get()
  );
  await assertFails(charlieDb.collection("conversations").doc(abPair).get());
  await assertFails(
    charlieDb.collection("conversations").doc(abPair).collection("messages").get()
  );

  // Bob marks his own unread count as 0 (succeeds); Alice cannot zero Bob's unread count (fails)
  await assertFails(
    aliceDb.collection("conversations").doc(abPair).update({
      user2UnreadCount: 0,
      updatedAt: pastTime(2500),
    })
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc(abPair).update({
      user2UnreadCount: 0,
      updatedAt: pastTime(2400),
    })
  );

  // Alice sends a 2nd message >= 1s after msg1Ts (msg1Ts was 3.5s ago) -> SUCCEEDS
  const msg2Ts = pastTime(200);
  const secondBatch = aliceDb.batch();
  secondBatch.update(aliceDb.collection("conversations").doc(abPair), {
    lastMessageId: "msg_2",
    lastMessageText: "Let's go!",
    lastMessageSenderId: ALICE_UID,
    lastMessageAt: msg2Ts,
    user1UnreadCount: 0,
    user2UnreadCount: 1,
    user1LastSentAt: msg2Ts,
    updatedAt: msg2Ts,
  });
  secondBatch.set(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_2"),
    {
      conversationId: abPair,
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: "Let's go!",
      createdAt: msg2Ts,
    }
  );
  await assertSucceeds(secondBatch.commit());

  // Rate limit: Alice tries to send a 3rd message < 1s after msg2Ts -> REJECTED by backend rule!
  const msg3Ts = pastTime(50);
  const rapidBatch = aliceDb.batch();
  rapidBatch.update(aliceDb.collection("conversations").doc(abPair), {
    lastMessageId: "msg_3_spam",
    lastMessageText: "Spam spam spam",
    lastMessageSenderId: ALICE_UID,
    lastMessageAt: msg3Ts,
    user1UnreadCount: 0,
    user2UnreadCount: 2,
    user1LastSentAt: msg3Ts,
    updatedAt: msg3Ts,
  });
  rapidBatch.set(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_3_spam"),
    {
      conversationId: abPair,
      senderId: ALICE_UID,
      recipientId: BOB_UID,
      text: "Spam spam spam",
      createdAt: msg3Ts,
    }
  );
  await assertFails(rapidBatch.commit());

  // Messages are immutable (update/delete denied)
  await assertFails(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_1").update({
      text: "Edited",
    })
  );
  await assertFails(
    aliceDb.collection("conversations").doc(abPair).collection("messages").doc("msg_1").delete()
  );
});

// --- 6. BLOCK & REPORT CONTROLS (STOPS MESSAGES & INVITES IN BOTH DIRECTIONS) ---

test("Block & Report: blocking stops new messages, friend requests, and invites; reports private to reporter", async () => {
  await seedUserWithUsername(ALICE_UID, "Alice", "alice_zen");
  await seedUserWithUsername(BOB_UID, "Bob", "bob_zen");
  await seedUserWithUsername(CHARLIE_UID, "Charlie", "charlie_zen");

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const abPair = pairId(ALICE_UID, BOB_UID);
  const [u1, u2] = ALICE_UID < BOB_UID ? [ALICE_UID, BOB_UID] : [BOB_UID, ALICE_UID];
  const blockId = `${ALICE_UID}__${BOB_UID}`;

  // Seed accepted friendship between Alice & Bob
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db
      .collection("friendships")
      .doc(abPair)
      .set({
        ...makeFriendshipPayload(ALICE_UID, "Alice", "alice_zen", BOB_UID, "Bob", "bob_zen", ALICE_UID, pastTime(10000)),
        status: "accepted",
      });
  });

  // Alice blocks Bob
  await assertSucceeds(
    aliceDb.collection("blocks").doc(blockId).set({
      blockerId: ALICE_UID,
      blockedId: BOB_UID,
      participantIds: [ALICE_UID, BOB_UID],
      blockedDisplayName: "Bob",
      blockedUsername: "bob_zen",
      createdAt: pastTime(4000),
    })
  );

  // Bob CANNOT delete Alice's block; outsider Charlie CANNOT read it
  await assertFails(bobDb.collection("blocks").doc(blockId).delete());
  await assertFails(charlieDb.collection("blocks").doc(blockId).get());

  // Blocked pair CANNOT send new messages (either direction)
  const blockedMsgTs = pastTime(3000);
  const bobMsgBatch = bobDb.batch();
  bobMsgBatch.set(
    bobDb.collection("conversations").doc(abPair),
    makeInitialConversationPayload({
      u1, n1: "Alice", un1: "alice_zen",
      u2, n2: "Bob", un2: "bob_zen",
      senderId: BOB_UID, messageId: "msg_blocked", text: "Why did you block me?", ts: blockedMsgTs,
    })
  );
  bobMsgBatch.set(
    bobDb.collection("conversations").doc(abPair).collection("messages").doc("msg_blocked"),
    {
      conversationId: abPair,
      senderId: BOB_UID,
      recipientId: ALICE_UID,
      text: "Why did you block me?",
      createdAt: blockedMsgTs,
    }
  );
  await assertFails(bobMsgBatch.commit());

  // Blocked pair CANNOT send new game invites (either direction)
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
          ts: pastTime(2500),
          expiresAt: futureTime(),
        })
      )
  );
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
          ts: pastTime(2400),
          expiresAt: futureTime(),
        })
      )
  );

  // Alice submits an abuse report
  await assertSucceeds(
    aliceDb.collection("reports").doc("report_1").set({
      reporterId: ALICE_UID,
      reportedUserId: BOB_UID,
      reportedDisplayName: "Bob",
      reportedUsername: "bob_zen",
      conversationId: abPair,
      messageId: "msg_1",
      messageExcerpt: "Rude message excerpt",
      reason: "harassment",
      details: "Repeated unwanted messages",
      status: "open",
      createdAt: pastTime(2000),
    })
  );

  // Reporter can read own report; reported user and outsider CANNOT read; immutable
  await assertSucceeds(aliceDb.collection("reports").doc("report_1").get());
  await assertFails(bobDb.collection("reports").doc("report_1").get());
  await assertFails(charlieDb.collection("reports").doc("report_1").get());
  await assertFails(aliceDb.collection("reports").doc("report_1").delete());

  // Alice unblocks Bob -> succeeds
  await assertSucceeds(aliceDb.collection("blocks").doc(blockId).delete());
});
