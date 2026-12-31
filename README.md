# מרכז הניהול — אפליקציית אנדרואיד (APK)

אפליקציית WebView שעוטפת את מרכז הניהול (https://keen-semifreddo-6645c3.netlify.app/)
ונבנית אוטומטית ל-APK חתום דרך GitHub Actions.

## איך העדכונים עובדים
- **תוכן/ממשק:** מתעדכן לבד בכל פתיחה של האפליקציה (ה-WebView טוען את האתר החי). אין צורך להתקין מחדש.
- **העטיפה עצמה (האפליקציה):** משתנה לעיתים נדירות. כשיוצא APK חדש, האפליקציה מזהה אותו בפתיחה ומציעה התקנה בלחיצה אחת.

## הגדרה חד-פעמית

### 1. סודות (Secrets) ב-GitHub
בריפו: **Settings → Secrets and variables → Actions → New repository secret**, והוסף ארבעה:

| שם הסוד | ערך |
|---|---|
| `KEYSTORE_BASE64` | התוכן של הקובץ `release.keystore.b64` |
| `KEYSTORE_PASSWORD` | סיסמת המפתח |
| `KEY_ALIAS` | `merkaz` |
| `KEY_PASSWORD` | אותה סיסמה כמו `KEYSTORE_PASSWORD` |

> **גיבוי חשוב:** שמור את הקובץ `release.keystore` ואת הסיסמה במקום בטוח. בלעדיהם אי אפשר להוציא עדכונים לאותה אפליקציה.

### 2. בנייה
כל דחיפה (push) ל-main, או הרצה ידנית מלשונית **Actions**, בונה APK חתום ומפרסמת אותו תחת **Releases** (ותג `v<מספר>`).

### 3. התקנה בטלפון
הורד את `merkaz-hanihul.apk` מה-Release, העבר לטלפון והתקן. בפעם הראשונה אשר "התקנת אפליקציות ממקור זה".

## מבנה
- `app/src/main/java/.../MainActivity.kt` — ה-WebView: טעינת האתר, כפתור חזרה, דף לא-מקוון, הורדת/הדפסת PDF, בחירת קבצים.
- `app/src/main/java/.../UpdateManager.kt` — בדיקת עדכון מול GitHub Releases, הורדה והתקנה.
- `.github/workflows/build.yml` — בנייה וחתימה בענן.
