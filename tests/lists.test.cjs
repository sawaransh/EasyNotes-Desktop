const test = require('node:test')
const assert = require('node:assert/strict')
const { listEdit } = require('../desktop/lists.js')
test('Enter continues lists and resets completed tasks', () => {
  for (const [text, insert] of [['09. nine','\n10. '],['  - [X] done','\n  - [ ] '],['[ ] test','\n[ ] '],['2) two','\n3) ']])
    assert.equal(listEdit(text,text.length).insert,insert)
  assert.deepEqual(listEdit('a\n- [ ] ',8),{start:2,insert:''})
  for (const t of ['hello','1.23','\x60\x60\x60\n1. code']) assert.equal(listEdit(t,t.length),undefined)
})
test('moving a task preserves nested content, check state and surrounding prose', () => {
  const { moveTask } = require('../desktop/lists.js')
  const a = 'Title\n- [X] A\n  [ ] child\n- [ ] B\n  detail\nEnd'
  const b = 'Title\n- [ ] B\n  detail\n- [X] A\n  [ ] child\nEnd'
  assert.equal(moveTask(a,1,3),b)
  assert.equal(moveTask(b,3,1),a)
  assert.equal(moveTask(a,1,2),a)
})
