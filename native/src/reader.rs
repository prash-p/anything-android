//! Text recognition by the app: the engine's reading threads ask an
//! object of the JVM (`io.github.prashp.anything.engine.PageReader`) for
//! the words of a picture.
//!
//! On a phone the recogniser is a library of the app (ML Kit), which only
//! the JVM can reach. The engine draws the page of a scan or decodes a
//! photograph, hands the grey picture over, and gets the words back as
//! text, a line for each word and one after each line of words:
//!
//! ```text
//! w <left> <top> <width> <height> <the word>
//! l
//! ```
//!
//! with the positions in pixels of the picture.

use anything_core::ocr::{FoundWord, GrayPicture, HostRecognizer};
use jni::objects::{Global, JObject, JString, JValue};
use jni::{jni_sig, jni_str, JavaVM};

/// The words of a picture as a `PageReader` wrote them.
pub fn parse_words(text: &str) -> Result<Vec<Vec<FoundWord>>, String> {
    let mut lines = Vec::new();
    let mut line = Vec::new();
    for record in text.lines() {
        if record == "l" {
            if !line.is_empty() {
                lines.push(std::mem::take(&mut line));
            }
            continue;
        }
        if record.is_empty() {
            continue;
        }
        let mut fields = record.splitn(6, ' ');
        if fields.next() != Some("w") {
            return Err(format!("not a word: {record:?}"));
        }
        let mut rect = [0f32; 4];
        for value in &mut rect {
            *value = fields
                .next()
                .and_then(|field| field.parse().ok())
                .filter(|number: &f32| number.is_finite())
                .ok_or_else(|| format!("not a word: {record:?}"))?;
        }
        let Some(word) = fields.next().filter(|word| !word.trim().is_empty()) else {
            continue;
        };
        let [left, top, width, height] = rect;
        line.push(FoundWord {
            text: word.to_string(),
            left,
            top,
            width,
            height,
        });
    }
    if !line.is_empty() {
        lines.push(line);
    }
    Ok(lines)
}

/// A `PageReader` of the JVM, as the engine's recogniser.
pub struct JvmReader {
    vm: JavaVM,
    reader: Global<JObject<'static>>,
}

impl JvmReader {
    pub fn new(vm: JavaVM, reader: Global<JObject<'static>>) -> JvmReader {
        JvmReader { vm, reader }
    }
}

impl HostRecognizer for JvmReader {
    fn recognize(
        &self,
        picture: GrayPicture<'_>,
        languages: &[String],
    ) -> Result<Vec<Vec<FoundWord>>, String> {
        // The engine's threads are not the JVM's: each call attaches the
        // thread for as long as it takes, which is nothing next to the
        // reading itself.
        let answer = self
            .vm
            .attach_current_thread_for_scope(|env| -> jni::errors::Result<Option<String>> {
                let pixels = env.byte_array_from_slice(picture.pixels)?;
                let languages = JString::from_str(env, languages.join(","))?;
                let answer = env
                    .call_method(
                        &self.reader,
                        jni_str!("read"),
                        jni_sig!("([BIILjava/lang/String;)Ljava/lang/String;"),
                        &[
                            JValue::Object(pixels.as_ref()),
                            JValue::Int(picture.width as i32),
                            JValue::Int(picture.height as i32),
                            JValue::Object(languages.as_ref()),
                        ],
                    )?
                    .l()?;
                if answer.is_null() {
                    return Ok(None);
                }
                let answer = env.cast_local::<JString>(answer)?;
                Ok(Some(answer.try_to_string(env)?))
            })
            .map_err(|e| format!("the app could not read the page: {e}"))?;
        parse_words(&answer.unwrap_or_default())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn words_come_back_line_by_line() {
        let lines = parse_words(
            "w 10 20 30.5 8 Total:\nw 50 20 30 8 12,40 €\nl\n\nl\nw 10 40 60 8 Thank\n",
        )
        .unwrap();
        assert_eq!(lines.len(), 2);
        assert_eq!(lines[0].len(), 2);
        assert_eq!(lines[0][0].text, "Total:");
        assert_eq!(
            (
                lines[0][0].left,
                lines[0][0].top,
                lines[0][0].width,
                lines[0][0].height
            ),
            (10.0, 20.0, 30.5, 8.0)
        );
        // A word keeps what is in it; the engine cleans it.
        assert_eq!(lines[0][1].text, "12,40 €");
        assert_eq!(lines[1][0].text, "Thank");
        // Nothing legible is no words, and no failure.
        assert_eq!(parse_words("").unwrap(), Vec::<Vec<FoundWord>>::new());
        assert_eq!(
            parse_words("w 1 2 3 4 \nl\n").unwrap(),
            Vec::<Vec<FoundWord>>::new()
        );
        // Anything else is a reader that does not keep to the form.
        assert!(parse_words("hello").is_err());
        assert!(parse_words("w 1 2 x 4 word").is_err());
        assert!(parse_words("w 1 2 NaN 4 word").is_err());
    }
}
