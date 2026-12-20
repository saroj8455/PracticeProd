import { convertToParamMap } from '@angular/router';
import { toQuery } from './order-list.component';

describe('toQuery (URL -> API query)', () => {
  it('uses defaults for an empty URL', () => {
    expect(toQuery(convertToParamMap({}))).toEqual({ status: null, page: 0, size: 20, sort: 'id', direction: 'desc' });
  });

  it('keeps valid values', () => {
    const q = toQuery(convertToParamMap({ status: 'PAID', page: '3', size: '50', sort: 'total', direction: 'asc' }));
    expect(q).toEqual({ status: 'PAID', page: 3, size: 50, sort: 'total', direction: 'asc' });
  });

  it('sanitises garbage instead of sending it to the API', () => {
    const q = toQuery(convertToParamMap({ status: 'NOPE', page: '-5', size: '99999', sort: 'name;drop', direction: 'x' }));
    expect(q).toEqual({ status: null, page: 0, size: 20, sort: 'id', direction: 'desc' });
  });
});
