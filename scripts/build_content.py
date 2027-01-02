"""Export immutable verified lesson bundles and a catalog for offline clients."""
from pathlib import Path
import json,hashlib,zipfile,shutil,re
ROOT=Path(__file__).resolve().parents[1];SITE=ROOT/'site/dist';OUT=ROOT/'cloud/dist';APP=ROOT/'android/app/src/main/assets/site'
QUIZ_ZH_NOTE=re.compile(r'\s*[（(][^）)]*[A-Za-z][^）)]*[）)]')
def clean_quiz_zh(s):return QUIZ_ZH_NOTE.sub('',str(s or '')).strip()
def data(path):return json.loads(path.read_text().split('=',1)[1].strip().rstrip(';'))
import argparse
parser=argparse.ArgumentParser();parser.add_argument('--bundle-android',action='store_true');args=parser.parse_args()
if OUT.exists():shutil.rmtree(OUT)
OUT.mkdir(parents=True,exist_ok=True)
if args.bundle_android and APP.exists():shutil.rmtree(APP)
bases=[OUT,APP] if args.bundle_android else [OUT]
courses=data(SITE/'courses.js')
used={'.well-known/assetlinks.json','passkey-setup/index.html','passkey-probe/index.html','index.html','landing.css','app.html','lesson.html','expressions.html','expressions.js','expr-quiz.js','library-browse.js','split-shell.js','app.js','style.css','courses.js','home.js','lesson-loader.js','motion.css','motion.js','reading-trace.js','icon.svg','app-icon.png'}
for c in courses:
 lesson=data(SITE/'lessons'/f'{c["id"]}.js');files={g['audioFile'] for g in lesson['groups']+lesson['drill']};files.update([lesson['continuous']['audioFile']] if lesson.get('continuous') else []);used.update(files);used.add(c['cover']);used.add('lessons/'+c['id']+'.js')
 buf=ROOT/'cloud'/f'{c["id"]}.zip'
 with zipfile.ZipFile(buf,'w',zipfile.ZIP_DEFLATED) as z:
  def add(name,bytes):
   info=zipfile.ZipInfo(name,date_time=(2026,1,1,0,0,0));info.compress_type=zipfile.ZIP_DEFLATED;z.writestr(info,bytes)
  add('lesson.json',json.dumps(lesson,ensure_ascii=False,separators=(',',':')).encode('utf-8'))
  for f in sorted(files):add(f,(SITE/f).read_bytes())
 digest=hashlib.sha256(buf.read_bytes()).hexdigest();dest=f'packages/{c["id"]}-{digest[:16]}.zip';(OUT/dest).parent.mkdir(exist_ok=True);shutil.move(buf,OUT/dest)
 c.update(version=digest[:16],sha256=digest,bundle=dest,bundleBytes=(OUT/dest).stat().st_size)
 expressions=[{k:v for k,v in {'group':g['id'],'text':e['text'],'phrase':e['phrase'],'zh':e['zh'],'sentence':' '.join(p['text'] for p in g['phrases']).strip(),'sentenceZh':clean_quiz_zh(g.get('zh','')),'zhSpan':str(e.get('zhSpan','')).strip()}.items() if k!='zhSpan' or v} for g in lesson['groups'] for e in g.get('expressions',[])]
 if expressions:c['expressions']=expressions
for f in used:
 for base in bases:
  if base==APP and not (f.startswith(('audio/','clips-v5/','covers/'))):continue
  (base/f).parent.mkdir(parents=True,exist_ok=True);shutil.copy2(SITE/f,base/f)
if args.bundle_android:
 for c in courses:
  target=APP/'lessons'/f'{c["id"]}.json';target.parent.mkdir(parents=True,exist_ok=True);target.write_text(json.dumps(data(SITE/'lessons'/f'{c["id"]}.js'),ensure_ascii=False))
catalog=json.dumps(dict(schemaVersion=1,courses=courses),ensure_ascii=False,indent=2)
for base in bases:(base/'catalog.json').write_text(catalog)
(OUT/'_headers').write_text('/passkey-setup/*\n  Cache-Control: no-store\n  Referrer-Policy: no-referrer\n/passkey-probe/*\n  Cache-Control: no-store\n  Referrer-Policy: no-referrer\n/.well-known/assetlinks.json\n  Content-Type: application/json\n  Cache-Control: max-age=300\n/catalog.json\n  Cache-Control: no-cache\n/packages/*\n  Cache-Control: public, max-age=31536000, immutable\n')
assets=list(OUT.rglob('*'));files=[f for f in assets if f.is_file()]
assert len(files)<=19000,'Free static asset file budget exceeded'
assert all(f.stat().st_size<=25*1024*1024 for f in files),'Free static asset size exceeded'
print(f'{len(courses)} courses, {len(files)} public files; all within free asset limits')
