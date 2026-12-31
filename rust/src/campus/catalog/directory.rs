//! The public faculty directory uses different field names from the generic catalog.
//! Normalize only documented display fields here. No raw response, avatars or remote links.
use super::{Error, Result, Value, json};

fn text<'a>(row: &'a Value, keys: &[&str]) -> Option<&'a str> {
    keys.iter()
        .filter_map(|k| row[k].as_str().map(str::trim))
        .find(|s| !s.is_empty())
}

pub(super) fn faculty(reply: Value) -> Result<Value> {
    let rows = reply["teacherData"]
        .as_array()
        .ok_or(Error::Schema("教师列表"))?;
    let mut out = Vec::with_capacity(rows.len());
    for row in rows {
        let name = text(row, &["name", "teacherName", "teachername", "ename"])
            .ok_or(Error::Schema("教师姓名"))?;
        let mut person = json!({"name": name});
        for (key, aliases) in [
            ("nameEn", &["ename", "nameEn"][..]),
            (
                "department",
                &[
                    "unit",
                    "collegeName",
                    "departmentName",
                    "department",
                    "college",
                    "academy",
                    "unitName",
                    "school",
                ],
            ),
            (
                "professionalTitle",
                &["prorank", "professionalTitle", "title"],
            ),
            ("position", &["job", "position"]),
            ("discipline", &["discipline"]),
            ("degree", &["degree"]),
            ("office", &["officeLocation", "office"]),
            ("phone", &["phone", "contact"]),
            ("email", &["email"]),
        ] {
            if let Some(value) = text(row, aliases) {
                person[key] = json!(value);
            }
        }
        if let Some(directions) = row["researchDirectionList"].as_array() {
            let names: Vec<_> = directions
                .iter()
                .filter_map(|v| text(v, &["researchDirectionTitle"]))
                .collect();
            if !names.is_empty() {
                person["research"] = json!(names.join("、"));
            }
        }
        out.push(person);
    }
    Ok(json!({"teacherData": out, "totalnum": reply["totalnum"]}))
}

#[test]
fn directory_normalizes_display_fields_without_url_or_profile() {
    let page = faculty(json!({"totalnum":"2","teacherData":[
        {"name":"甲","prorank":"教授","unit":"","collegeName":"甲学院","officeLocation":"甲楼",
        "url":"not-a-display-field","profile":"ignored","researchDirectionList":[{"researchDirectionTitle":"光学"}]},
        {"teachername":"乙","department":"乙学院","phone":"000-000","email":"example@example.invalid"}
    ]})).unwrap();
    assert_eq!(
        page["teacherData"][0],
        json!({"name":"甲","professionalTitle":"教授","department":"甲学院","office":"甲楼","research":"光学"})
    );
    assert_eq!(page["teacherData"][1]["name"], "乙");
    assert_eq!(page["totalnum"], "2");
    assert!(faculty(json!({"teacherData":[{"name":""}]})).is_err());
}
