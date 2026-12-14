# Integrating the trained recommenders into the app

This is the build spec for the Kotlin side. The Python training code is in `ml/`. The trained files are in `app/src/main/assets/recsys/`. Design rationale and sources are in the capstone docs, not in this repo.

## Assets (app/src/main/assets/recsys/)

| File | Format | Contents |
|---|---|---|
| `recipes.json.gzip` | gzip JSON array (not `.gz`: the Android build unpacks `.gz` assets and drops the suffix) | Meal catalogue (~25K Food.com/HUMMUS recipes). Each recipe has: `id, title, minutes, servings, ingredients[], steps[], kcal, protein, carbs, fat, satFat, sugar, sodiumMg, fiber, servingGrams, fsaPoints (4 best..12 worst, may be null), whoScore and nutriScore (HUMMUS normalised, 0..100, higher = healthier), logPop, attrs[] (indices into flavour_vocab), url`. Catalogue index = array position. |
| `recipe_neighbours.bin` | little-endian | Header `"NBR1"`, uint32 count, uint32 maxK. Then, for each recipe in catalogue order: uint16 n, followed by n × (uint32 neighbourIndex, float32 weight). |
| `flavour_vocab.json` | JSON | `attributes[] {key, kind: tag/ingredient, label}`, `baseRates[]` (population share of liked recipes that have each attribute) |
| `meal_model.json` | JSON | `features [knn, profile, log_pop, health]`, `weights` (chosen by grid search on validation NDCG@10, plus a 0.5 health boost), `scaling`, `quizWeight`, `profileSmoothing` (5), `dislikePenalty` (0.5) |
| `workout_model.json` | JSON | `pairs {exerciseDbId: [[otherId, weight]...]}`, `goal_popularity {strength/hypertrophy/strength_and_hypertrophy: {id: logCount}}`, `weights {pairing, goal_popularity, style_profile, done_before}`, `split_templates {daysPerWeek: {day_types, exercises_per_day}}`, `compound_first_share` |
| `exercise_attributes.json` | JSON | `{exerciseDbId: {level, mechanic, force, met}}` from free-exercise-db (public domain) and MoveKit (CC BY 4.0, attribution "Exercise data by MoveKit") |

## Pure model code (model/recommendation/, unit-tested, no Android imports)

1. **`BayesianLinearLearner`**: the shared learner (Personalized HeartSteps, Liao et al. 2020).
   - State: precision matrix `P` (d×d) and vector `b`. The mean is `P⁻¹b`.
   - `update(x, reward)`: `P += xxᵀ/σ²`, `b += x·r/σ²`, with σ² = 0.25.
   - `sample(rng, exploreScale)`: draw from N(mean, exploreScale·P⁻¹) using Cholesky. Both engines pass 0 (no exploration), so they use the posterior mean.
   - Prior comes from the asset weights. Serialise to and from a FloatArray so it can be persisted per user (Firestore `users/{uid}/learner/{meal|workout}`).
   - Rewards: COMPLETED/logged = 1, ACCEPTED = 0.7, DISMISSED or skipped after SHOWN = 0. Hook these into the existing `RecommendationFeedback` events.
2. **`FlavourProfile`**: per attribute,
   `lift = ln(((likedWithAttr + s·base) / (nLiked + s)) / base)`, minus `0.5·max(0, dislikeLift)`.
   - Likes are meals logged, repeated or rated 4–5. Dislikes are dismissals or 1–2★.
   - Quiz answers add pseudo-counts (liked = +3, disliked = +3 to the dislike side).
   - `topLikes(n)` and `topAvoids(n)` return labels for the profile screen.
3. **`MealEngineV2`** (implements the existing `RecommendationEngine` interface if it fits; otherwise a new one):
   1. **Hard filters:** diet preference and restrictions, matched against attrs and ingredient text (e.g. vegetarian removes meat and seafood tags). Also remove anything over the remaining kcal for the day.
   2. **Features per candidate** (see `featureTransform` in meal_model.json):
      - `knn` = Σ neighbour weight over liked recipes − 0.5·Σ over disliked, clipped at 0, `log1p`, then z-scored across candidates for this user
      - `profile` = attrs · profile / √(|attrs|+1), z-scored across candidates
      - `log_pop` = (logPop − logPopMean)/logPopStd
      - `health` = −(fsaPoints − fsaMean)/fsaStd (null fsaPoints → fsaMean)
      - Shipped weights: knn 0.25, profile 0, log_pop 1, health 0.5. Profile weight 0 is what validation chose: it adds no ranking accuracy, so it drives explanations and the profile screen, and the on-phone learner can raise it per user.
   3. **Score** = learner sample · features. Then a tie-break toward the remaining protein target.
   4. Show the top 5 with reasons, e.g. "Similar to X you liked", "Matches your love of Indian", "FSA: 2 green, 2 amber".
   5. **Healthier swap:** among the recipe's neighbours, pick the most similar one with strictly fewer fsaPoints.
4. **`WorkoutEngineV2`:**
   1. **Split template:** use the most common day type for the user's days per week (from `split_templates`). Exercises per day = template median, capped by session time.
   2. **Hard filters (ACSM 2026):** equipment owned, level ≤ user level (from `exercise_attributes`), no muscle trained in the last 48 h, injured areas excluded.
   3. Pick the anchor first: the highest-scoring compound for the day's main body part.
   4. **Greedy add.** Each candidate is scored by learner sample · [z(log1p(10·Σ pair weight with already-picked)), z(goal popularity), z(done before), attribute indicators (equipment, body part), 1]. The attribute weights are the user's training-style profile. Their prior is 0, and the general weights' prior comes from `weights` × 0.15.
   5. **Prescription (ACSM 2026 position stand, Currier et al. 2026):**
      - strength: ≥80% 1RM, 2–3 sets, compound first
      - hypertrophy: 8–12 reps, ≥10 sets per muscle per week (cap 20)
      - power: 30–70% 1RM, ≤24 total reps
      - effort for all goals: stop at ~2–3 RIR
      - Load = %1RM × Epley e1RM, using only sets ≤10 reps.
   6. **Progression:** if every set has RIR > 3 at target reps, add +2–5% (upper body) or +5–10% (lower body). These are ACSM 2009 increments.
   7. Reasons, e.g. "Often paired with Bench Press in coach programs", "You like dumbbells", "Chest is due".
5. **`FeatureFlags.USE_RESEARCH_ENGINE`** (local.properties → BuildConfig, default true). The old engines stay available for the side-by-side demo.

## Data the app must start storing
- Per workout set: load kg, reps, RIR.
- Profile: days per week, session minutes, injuries, quiz answers.
- Health Connect: persist each day.
- Learner state per user.

## UI
- **Onboarding quiz** (after register, and reachable from Profile):
  - Meals: pick liked and disliked cuisines and ingredients from ~30 chips taken from `flavour_vocab`.
  - Workouts: goal, days/week, minutes, equipment, liked/hated exercises, injuries.
- **Profile screen:** "Your flavour profile" (top 5 likes and avoids) and "Your training style" (top attribute weights). Each has a reset button.
- **Meal list:** recommendations from the offline catalogue, with recipe detail from the asset (no Spoonacular call needed). Show FSA traffic lights. Add a "Healthier swap" button.

## Tests (JUnit, pure Kotlin)
- learner update and mean
- the sampler is deterministic with a seed
- flavour profile maths
- FSA points function
- ACSM prescription table per goal
- progression trigger
- engine filters (equipment, diet)
- neighbour binary parser
- end-to-end meal and workout engine on a tiny fixture

The existing tests must stay green.

## Implementation status (Dec 2026)
Done, in `model/recommendation/research/` (pure Kotlin, unit-tested) and the app layers:
- `BayesianLinearLearner`, `LearnerReplay` (the learner is rebuilt from the feedback log's score snapshots, so no extra Firestore collection is needed), `FlavourProfile`, `FsaTrafficLights`, `Acsm2026`, `NeighbourTable`, `MealCatalogue`, `WorkoutModel`, `MealEngineV2`, `WorkoutEngineV2`.
- Catalogue recipes use their Food.com id **negated** as the app id, so they never collide with Spoonacular ids. `RecipeRepository.getRecipeById` serves negative ids from the catalogue.
- `ResearchAssets` loads `assets/recsys/` once, off the main thread. `BuildConfig.USE_RESEARCH_ENGINE` (default true; `USE_RESEARCH_ENGINE=false` in local.properties switches back to the rule-based engines).
- Recipe detail: FSA lights and a "Healthier swap" button. Workout cards show load and target RIR.
- Profile: onboarding quiz (flavours, days/week, minutes, equipment, injuries), "Your flavour profile" and "Your training style", reset (ignores feedback before the reset time; nothing is deleted).
- `WorkoutItem` stores `loadKg` and `rir`.

Not done yet:
- A "how hard was that?" prompt after a set, so the real RIR is logged (completed exercises are logged at the prescribed load and RIR for now, so the progression rule does not fire until this exists).
- Persisting Health Connect data daily.
- Showing the quiz automatically right after registration (it is on the Profile tab).
