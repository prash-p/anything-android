//! What the app is told of a move, and of one that is taken back.
//!
//! The moving itself is the engine's (`anything_core::moving`), the same
//! that the desktop program does when files are cut and pasted. What there
//! is to say about it is the app's: these are the numbers for it.

use std::sync::Arc;

use anything_core::moving::{Answer, Back, Made, Moved, Plan, Progress};
use anything_core::table::join_path;
use serde::Serialize;

/// The move that is being made, and the last one that was.
#[derive(Default)]
pub struct Moving {
    /// What was looked at and waits for a word to go.
    pub plan: Option<Plan>,
    /// How far the one under way has come.
    pub progress: Option<Arc<Progress>>,
    /// The last one, as long as it can be taken back.
    pub made: Option<Made>,
}

/// What moving would do, before anything is done.
#[derive(Debug, Serialize)]
pub struct PlanRow {
    pub folder: String,
    /// How many can go.
    pub count: usize,
    /// Those of them whose names something in the folder has.
    pub taken: Vec<TakenRow>,
    /// In the folder already.
    pub here: usize,
    pub gone: usize,
    /// Folders that would have to go into themselves.
    pub into_itself: usize,
}

#[derive(Debug, Serialize)]
pub struct TakenRow {
    pub name: String,
    /// What has the name in the folder is a folder.
    pub is_dir: bool,
}

impl PlanRow {
    pub fn of(plan: &Plan) -> PlanRow {
        PlanRow {
            folder: plan.folder.clone(),
            count: plan.steps.len(),
            taken: plan
                .taken()
                .map(|step| TakenRow {
                    name: step.name.clone(),
                    is_dir: step.taken == Some(anything_core::moving::Kind::Folder),
                })
                .collect(),
            here: plan.here,
            gone: plan.gone,
            into_itself: plan.into_itself,
        }
    }
}

/// What became of a move.
#[derive(Debug, Serialize)]
pub struct MovedRow {
    pub folder: String,
    pub moved: usize,
    /// Where it was and where it is, if it was one.
    pub only: Option<(String, String)>,
    /// What made room, and is in the bin.
    pub replaced: usize,
    pub skipped: usize,
    pub failed: usize,
    pub reason: Option<String>,
    /// Not begun, because the user said stop.
    pub left: usize,
    pub here: usize,
    pub gone: usize,
    pub into_itself: usize,
}

impl MovedRow {
    pub fn of(plan: &Plan, outcome: &Moved) -> MovedRow {
        MovedRow {
            folder: plan.folder.clone(),
            moved: outcome.moved.len(),
            only: only(&outcome.moved),
            replaced: outcome.replaced.len(),
            skipped: outcome.skipped,
            failed: outcome.failed,
            reason: outcome.reason.clone(),
            left: outcome.left,
            here: plan.here,
            gone: plan.gone,
            into_itself: plan.into_itself,
        }
    }
}

/// What became of a move that was taken back.
#[derive(Debug, Serialize)]
pub struct BackRow {
    pub back: usize,
    /// Where it had gone and where it is again, if it was one.
    pub only: Option<(String, String)>,
    /// What had made room, and is still in the bin.
    pub put_away: usize,
    /// No longer where they were moved to.
    pub gone: usize,
    /// Something else has their names where they were.
    pub taken: usize,
    pub failed: usize,
    pub reason: Option<String>,
    pub stopped: usize,
    /// Some of it can be taken back yet.
    pub more: bool,
}

impl BackRow {
    pub fn of(outcome: &Back) -> BackRow {
        BackRow {
            back: outcome.back.len(),
            only: only(&outcome.back),
            put_away: outcome.put_away.len(),
            gone: outcome.gone,
            taken: outcome.taken,
            failed: outcome.failed,
            reason: outcome.reason.clone(),
            stopped: outcome.stopped,
            more: outcome.left.is_some(),
        }
    }
}

fn only(pairs: &[(String, String)]) -> Option<(String, String)> {
    match pairs {
        [pair] => Some(pair.clone()),
        _ => None,
    }
}

/// How far a move has come.
#[derive(Debug, Serialize)]
pub struct StandRow {
    /// Which of them it is at, counted from one.
    pub at: usize,
    pub total: usize,
    /// To another volume, which takes its time.
    pub copying: bool,
    pub name: String,
}

impl StandRow {
    pub fn of(progress: &Progress) -> StandRow {
        let stand = progress.stand();
        StandRow {
            at: stand.at,
            total: stand.total,
            copying: stand.copying,
            name: stand.name,
        }
    }
}

/// The app's word for what to do about names that are taken.
pub fn answer(word: &str) -> Option<Answer> {
    match word {
        "skip" => Some(Answer::Skip),
        "replace" => Some(Answer::Replace),
        "keep_both" => Some(Answer::KeepBoth),
        _ => None,
    }
}

/// Every path whose folder is another one after the move.
pub fn changed(plan: &Plan, outcome: &Moved) -> Vec<String> {
    let mut paths = both(&outcome.moved);
    paths.extend(outcome.replaced.iter().cloned());
    if outcome.failed > 0 {
        // A copy that could not be deleted where it was is in both places.
        for step in &plan.steps {
            paths.extend([step.from.clone(), join_path(&plan.folder, &step.name)]);
        }
    }
    paths
}

/// The same for a move that was taken back.
pub fn changed_back(made: &Made, outcome: &Back) -> Vec<String> {
    let mut paths = both(&outcome.back);
    paths.extend(outcome.restored.iter().cloned());
    if outcome.failed > 0 {
        paths.extend(both(&made.moved));
    }
    paths
}

fn both(pairs: &[(String, String)]) -> Vec<String> {
    pairs
        .iter()
        .flat_map(|(from, to)| [from.clone(), to.clone()])
        .collect()
}
