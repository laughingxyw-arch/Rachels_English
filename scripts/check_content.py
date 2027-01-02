from pathlib import Path
import json,hashlib,zipfile,io,wave,subprocess,tempfile,re
QUIZ_ZH_NOTE=re.compile(r'\s*[（(][^）)]*[A-Za-z][^）)]*[）)]')
ROOT=Path(__file__).resolve().parents[1];DIST=ROOT/'cloud/dist'
catalog=json.loads((DIST/'catalog.json').read_text());assert catalog['schemaVersion']==1
for c in catalog['courses']:
 b=(DIST/c['bundle']).read_bytes();assert hashlib.sha256(b).hexdigest()==c['sha256']
 with zipfile.ZipFile(io.BytesIO(b)) as z:
  assert z.testzip() is None
  names=set(z.namelist());lesson=json.loads(z.read('lesson.json'))
  for i,g in enumerate(lesson['groups']):
   assert g['id']==i and g['audioFile'] in names and g.get('zh')
   full_text=' '.join(p['text'] for p in g['phrases']).lower()
   for expr in g.get('expressions',[]):
    assert expr.get('text') and expr.get('phrase') and expr.get('zh')
    assert expr['text'].lower() in full_text, f"{c['id']} g{i}: expression {expr['text']!r} not found in {full_text!r}"
    if expr.get('zhSpan'):
     clean_zh=QUIZ_ZH_NOTE.sub('',str(g.get('zh',''))).strip()
     assert expr['zhSpan'] in clean_zh, f"{c['id']} g{i}: zhSpan {expr['zhSpan']!r} not found in {clean_zh!r}"
  for block in lesson['drill']:
   assert block['audioFile'] in names and len(block['plays'])==block['repeats']
  continuous=lesson.get('continuous')
  assert continuous is not None, 'New publications require a continuous dialogue master'
  if continuous:
   audio=z.read(continuous['audioFile']);assert hashlib.sha256(audio).hexdigest()==continuous['sha256']
   if continuous['audioFile'].endswith('.wav'):
    with wave.open(io.BytesIO(audio)) as w:
     assert (w.getframerate(),w.getnchannels(),w.getsampwidth())==(48000,2,2)
     assert abs(w.getnframes()/w.getframerate()-continuous['duration'])<1/48000
   else:
    assert continuous['audioFile'].endswith('.m4a'), 'Unsupported continuous audio format'
    with tempfile.NamedTemporaryFile(suffix='.m4a') as f:
     f.write(audio);f.flush()
     media=json.loads(subprocess.check_output(['ffprobe','-v','error','-show_entries','format=duration:stream=codec_name,sample_rate,channels','-of','json',f.name]))
     assert media['streams'][0]['codec_name']=='aac'
     assert int(media['streams'][0]['sample_rate']) in (44100,48000)
     assert media['streams'][0]['channels']==2
     assert abs(float(media['format']['duration'])-continuous['duration'])<.002
   starts=[g['start'] for g in lesson['groups']];assert all(a<b for a,b in zip(starts,starts[1:]))
   assert abs(starts[0]-continuous['sourceStart'])<.0001
   assert abs(max(g['end'] for g in lesson['groups'])-continuous['sourceStart']-continuous['duration'])<1/48000
  assert all(not n.startswith('/') and '..' not in n and '\\' not in n for n in names)
 print(c['id'],'bundle, translations, audio references and checksums passed')
