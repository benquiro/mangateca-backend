local t = redis.call('TIME')
local nowMicros = tonumber(t[1]) * 1000000 + tonumber(t[2])
local windowMs = tonumber(ARGV[1])
local windowMicros = windowMs * 1000
local limit = tonumber(ARGV[2])
local mode = ARGV[4] or 'consume'

redis.call('ZREMRANGEBYSCORE', KEYS[1], '-inf', nowMicros - windowMicros)
local count = redis.call('ZCARD', KEYS[1])
if count < limit then
	if mode == 'consume' then
		local member = string.format('%s:%06d:%s', t[1], tonumber(t[2]), ARGV[3])
		redis.call('ZADD', KEYS[1], nowMicros, member)
		redis.call('PEXPIRE', KEYS[1], windowMs)
	end
	return '1:0'
end

local oldest = redis.call('ZRANGE', KEYS[1], 0, 0, 'WITHSCORES')
local retryAfter = 1
if oldest[2] then
	local remainingMicros = tonumber(oldest[2]) + windowMicros - nowMicros
	retryAfter = math.max(1, math.ceil(remainingMicros / 1000000))
end
return string.format('0:%d', retryAfter)
