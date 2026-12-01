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

function makeProfilePayload(uid, displayName, ts) {
  return {
    userId: uid,
    displayName,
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

function makeLeaderboardPayload(uid, displayName, difficulty, ts) {
  return {
    userId: uid,
    displayName,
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

function makeMatchPayload(p1, p2, difficulty, ts) {
  return {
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

// --- 2. PLAYER PROFILES & ANTI-CHEAT RATING UPDATES ---

test("PlayerProfile: owner create, cross-user denial, shadow-field & forged-rating rejection", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastTime(5000);

  // Valid initial profile at 1200 across Easy/Medium/Hard
  await assertSucceeds(
    aliceDb
      .collection("playerProfiles")
      .doc(ALICE_UID)
      .set(makeProfilePayload(ALICE_UID, "Alice", ts))
  );

  // Reject extra @DocumentId 'id' field or ghost fields on create
  await assertFails(
    bobDb
      .collection("playerProfiles")
      .doc(BOB_UID)
      .set({ ...makeProfilePayload(BOB_UID, "Bob", ts), id: BOB_UID })
  );

  // Reject forged starting rating != 1200
  await assertFails(
    bobDb
      .collection("playerProfiles")
      .doc(BOB_UID)
      .set({ ...makeProfilePayload(BOB_UID, "Bob", ts), hardRating: 2500 })
  );

  // Reject future timestamp
  await assertFails(
    bobDb
      .collection("playerProfiles")
      .doc(BOB_UID)
      .set(makeProfilePayload(BOB_UID, "Bob", new Date(Date.now() + 60000)))
  );

  // Cross-user read & write denied
  await assertFails(bobDb.collection("playerProfiles").doc(ALICE_UID).get());
  await assertFails(
    bobDb
      .collection("playerProfiles")
      .doc(ALICE_UID)
      .update({ displayName: "Hacked", updatedAt: pastTime(1000) })
  );

  // Valid displayName sync succeeds
  await assertSucceeds(
    aliceDb
      .collection("playerProfiles")
      .doc(ALICE_UID)
      .update({ displayName: "Alice Zen", updatedAt: pastTime(1000) })
  );

  // Rating update without a real completed match fails
  await assertFails(
    aliceDb.collection("playerProfiles").doc(ALICE_UID).update({
      easyRating: 1216,
      easyWins: 1,
      lastAppliedMatchId: "nonexistent_match",
      updatedAt: pastTime(500),
    })
  );
});

// --- 3. PER-LEVEL LEADERBOARDS ---

test("Leaderboards: scoped rating query succeeds, unfiltered rejected, cross-difficulty update blocked", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastTime(8000);

  await assertSucceeds(
    aliceDb
      .collection("leaderboards")
      .doc("easy")
      .collection("entries")
      .doc(ALICE_UID)
      .set(makeLeaderboardPayload(ALICE_UID, "Alice", "easy", ts))
  );
  await assertSucceeds(
    aliceDb
      .collection("leaderboards")
      .doc("hard")
      .collection("entries")
      .doc(ALICE_UID)
      .set(makeLeaderboardPayload(ALICE_UID, "Alice", "hard", ts))
  );

  // Exact Kotlin repository leaderboard query succeeds
  await assertSucceeds(
    bobDb
      .collection("leaderboards")
      .doc("easy")
      .collection("entries")
      .where("rating", ">=", 100)
      .orderBy("rating", "desc")
      .limit(25)
      .get()
  );

  // Unfiltered list fails
  await assertFails(
    bobDb.collection("leaderboards").doc("easy").collection("entries").get()
  );

  // Seed a completed EASY match between Alice and Bob
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx
      .firestore()
      .collection("matches")
      .doc("match_easy_1")
      .set({
        ...makeMatchPayload(ALICE_UID, BOB_UID, "easy", ts),
        status: "completed",
        player1Solved: 51,
        winnerId: ALICE_UID,
        finishReason: "solved",
        winnerTimeSeconds: 95,
      });
  });

  // Alice can apply the completed EASY match to her EASY leaderboard entry
  await assertSucceeds(
    aliceDb
      .collection("leaderboards")
      .doc("easy")
      .collection("entries")
      .doc(ALICE_UID)
      .update({
        rating: 1217,
        wins: 1,
        lastAppliedMatchId: "match_easy_1",
        updatedAt: pastTime(1000),
      })
  );

  // Alice CANNOT apply the same match twice
  await assertFails(
    aliceDb
      .collection("leaderboards")
      .doc("easy")
      .collection("entries")
      .doc(ALICE_UID)
      .update({
        rating: 1233,
        wins: 2,
        lastAppliedMatchId: "match_easy_1",
        updatedAt: pastTime(500),
      })
  );

  // Alice CANNOT apply an EASY match to her HARD leaderboard
  await assertFails(
    aliceDb
      .collection("leaderboards")
      .doc("hard")
      .collection("entries")
      .doc(ALICE_UID)
      .update({
        rating: 1217,
        wins: 1,
        lastAppliedMatchId: "match_easy_1",
        updatedAt: pastTime(500),
      })
  );
});

// --- 4. MATCHMAKING QUEUES & ATOMIC MATCH CLAIM ---

test("Queues: waiting query, heartbeat, atomic batch match claim succeeds, bogus claim fails", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const ts = pastTime(6000);

  // Alice and Bob enter the medium queue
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

  // Exact Kotlin waiting query succeeds; unfiltered query fails
  await assertSucceeds(
    bobDb
      .collection("queues")
      .doc("medium")
      .collection("players")
      .where("status", "==", "waiting")
      .limit(50)
      .get()
  );
  await assertFails(
    bobDb.collection("queues").doc("medium").collection("players").get()
  );

  // Heartbeat update by owner succeeds
  await assertSucceeds(
    aliceDb
      .collection("queues")
      .doc("medium")
      .collection("players")
      .doc(ALICE_UID)
      .update({ updatedAt: pastTime(3000) })
  );

  // Bogus claim on Alice without creating /matches/fake_match fails (Atomicity Guarantee!)
  await assertFails(
    bobDb
      .collection("queues")
      .doc("medium")
      .collection("players")
      .doc(ALICE_UID)
      .update({
        status: "matched",
        matchId: "fake_match",
        updatedAt: pastTime(2000),
      })
  );

  // Atomic batch: create match + mark both queue entries matched succeeds
  const matchTs = pastTime(1000);
  const batch = bobDb.batch();
  batch.set(
    bobDb.collection("matches").doc("match_med_1"),
    makeMatchPayload(ALICE_UID, BOB_UID, "medium", matchTs)
  );
  batch.update(
    bobDb
      .collection("queues")
      .doc("medium")
      .collection("players")
      .doc(ALICE_UID),
    { status: "matched", matchId: "match_med_1", updatedAt: matchTs }
  );
  batch.update(
    bobDb
      .collection("queues")
      .doc("medium")
      .collection("players")
      .doc(BOB_UID),
    { status: "matched", matchId: "match_med_1", updatedAt: matchTs }
  );
  await assertSucceeds(batch.commit());
});

// --- 5. LIVE 1V1 MATCHES, PER-PLAYER ISOLATION & TERMINAL LOCKING ---

test("Matches: participant isolation, per-player progress fields, atomic finish, and terminal lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const ts = pastTime(10000);

  await assertSucceeds(
    aliceDb
      .collection("matches")
      .doc("match_hard_1")
      .set(makeMatchPayload(ALICE_UID, BOB_UID, "hard", ts))
  );

  // Outsider Charlie cannot read or update the match
  await assertFails(charlieDb.collection("matches").doc("match_hard_1").get());
  await assertFails(
    charlieDb
      .collection("matches")
      .doc("match_hard_1")
      .update({ player1Solved: 10, updatedAt: pastTime(5000) })
  );

  // Alice can update her own progress
  await assertSucceeds(
    aliceDb.collection("matches").doc("match_hard_1").update({
      player1Solved: 14,
      player1Mistakes: 1,
      updatedAt: pastTime(4000),
    })
  );

  // Alice CANNOT tamper with Bob's progress or puzzleDigits
  await assertFails(
    aliceDb.collection("matches").doc("match_hard_1").update({
      player2Solved: 0,
      player2Mistakes: 3,
      updatedAt: pastTime(3500),
    })
  );

  // Alice CANNOT claim solved win before reaching editableCount (51)
  await assertFails(
    aliceDb.collection("matches").doc("match_hard_1").update({
      player1Solved: 20,
      status: "completed",
      winnerId: ALICE_UID,
      finishReason: "solved",
      winnerTimeSeconds: 45,
      updatedAt: pastTime(3000),
    })
  );

  // Bob completes all 51 cells and claims valid win
  await assertSucceeds(
    bobDb.collection("matches").doc("match_hard_1").update({
      player2Solved: 51,
      player2Mistakes: 0,
      status: "completed",
      winnerId: BOB_UID,
      finishReason: "solved",
      winnerTimeSeconds: 112,
      updatedAt: pastTime(2000),
    })
  );

  // Terminal State Locking: Alice CANNOT overwrite completed match
  await assertFails(
    aliceDb.collection("matches").doc("match_hard_1").update({
      player1Solved: 51,
      status: "completed",
      winnerId: ALICE_UID,
      finishReason: "solved",
      winnerTimeSeconds: 115,
      updatedAt: pastTime(1000),
    })
  );

  // Deleting matches is forbidden
  await assertFails(aliceDb.collection("matches").doc("match_hard_1").delete());
});
