// The browser prototype and the offline Figma importer consume the same design tokens.
const AIRPLAY_KIT = Object.freeze({
  color: {
    ink:'#101115', surface:'#1B1C22', raised:'#292B34', line:'#454751',
    paper:'#F4F3F7', mute:'#B9BAC4', mint:'#A6F3D4', warning:'#FFB79F',
    nickel:'#B9BAC6', silver:'#DADBE3', darkText:'#141719'
  },
  type:{family:'Manrope',display:108,title:72,body:36,caption:26,label:30},
  layout:{side:[116,96,72],gutter:[40,32,24],step:8,spacing:{rowGap:16,controlGap:24,sectionGap:48}},
  radius:{card:30,row:22,key:26,pill:48},
  metal:{
    chrome:['#F4F3F7','#A5A6B5','#373842','#E0E1E9','#90929F'],
    satin:['#32343F','#24262E','#191A20'],
    selected:['#C4F5E3','#EFF5F1','#A6E6CA']
  },
  motion:{focus:1600,focusPasses:3,settle:320,press:340,playback:600,reduced:120}
});
