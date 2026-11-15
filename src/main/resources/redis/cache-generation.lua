local existing = redis.call('GET', KEYS[1])
if existing then
  return existing
end
local t = redis.call('TIME')
local generation = string.format('%s%06d', t[1], tonumber(t[2]))
redis.call('SET', KEYS[1], generation, 'NX')
return redis.call('GET', KEYS[1])
